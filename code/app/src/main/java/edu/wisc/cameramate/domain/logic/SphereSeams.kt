/* Generated with the assistance of Anthropic Claude */
package edu.wisc.cameramate.domain.logic

import kotlin.math.abs
import kotlin.math.min

/**
 * A coarse equirectangular grid for choosing seams (T-19). Each cell keeps up to [slots] shots that cover it, with the
 * shot's colour there (packed 0xRRGGBB, gains applied) and its feather weight (1 at the frame centre, 0 at the edge).
 * Columns wrap around (360°); rows do not.
 */
internal class SeamGrid(val width: Int, val height: Int, val slots: Int) {
    val cells = width * height
    val shot = IntArray(cells * slots) { -1 }
    val color = IntArray(cells * slots)
    val weight = FloatArray(cells * slots)

    /** Keeps the [slots] best-weighted shots per cell. */
    fun offer(cell: Int, s: Int, rgb: Int, w: Float) {
        val base = cell * slots
        var worst = -1
        for (k in 0 until slots) {
            if (shot[base + k] < 0) {
                worst = k
                break
            }
            if (worst < 0 || weight[base + k] < weight[base + worst]) worst = k
        }
        if (shot[base + worst] >= 0 && weight[base + worst] >= w) return
        shot[base + worst] = s
        color[base + worst] = rgb
        weight[base + worst] = w
    }

    fun slotOf(cell: Int, s: Int): Int {
        val base = cell * slots
        for (k in 0 until slots) if (shot[base + k] == s) return k
        return -1
    }

    fun maxWeight(cell: Int): Float {
        var best = 0f
        for (k in 0 until slots) if (shot[cell * slots + k] >= 0) best = maxOf(best, weight[cell * slots + k])
        return best
    }
}

/**
 * Chooses one shot per grid cell so seams run where neighbouring shots agree (T-19). The energy is
 *
 *  - a data term `dataWeight · (1 − w / wmax)`, preferring the shot whose centre is closest, and
 *  - a seam term for each pair of neighbouring cells with different shots: how much those two shots disagree at both
 *    cells (mean absolute RGB difference), or [forcedSeam] where neither covers the other's cell.
 *
 * It is minimised with α-expansion moves, each an exact s–t minimum cut (the seam term is a metric, so every move is
 * submodular). Objects that look different in two shots are therefore kept whole instead of being cut by a seam.
 */
internal class SeamLabeler(
    private val grid: SeamGrid,
    private val dataWeight: Double = 12.0,
    private val forcedSeam: Double = 40.0
) {
    private val w = grid.width
    private val h = grid.height

    /** Best shot per cell, or −1 where no shot covers it. */
    fun label(cycles: Int = 2, tick: () -> Unit = {}): IntArray {
        val labels = IntArray(grid.cells) { cell ->
            var best = -1
            var bestWeight = -1f
            for (k in 0 until grid.slots) {
                val s = grid.shot[cell * grid.slots + k]
                if (s >= 0 && grid.weight[cell * grid.slots + k] > bestWeight) {
                    bestWeight = grid.weight[cell * grid.slots + k]
                    best = s
                }
            }
            best
        }
        val shots = grid.shot.filter { it >= 0 }.distinct().sorted()
        var energy = energy(labels)
        repeat(cycles) {
            var improved = false
            for (alpha in shots) {
                tick()
                val proposal = expand(labels, alpha) ?: continue
                val proposed = energy(proposal)
                if (proposed < energy - 1e-6) {
                    proposal.copyInto(labels)
                    energy = proposed
                    improved = true
                }
            }
            if (!improved) return labels
        }
        return labels
    }

    private fun data(cell: Int, s: Int): Double {
        val slot = grid.slotOf(cell, s)
        if (slot < 0) return Double.POSITIVE_INFINITY
        val max = grid.maxWeight(cell)
        if (max <= 0f) return 0.0
        return dataWeight * (1.0 - grid.weight[cell * grid.slots + slot] / max)
    }

    /** Disagreement of shots [a] and [b] at [cell], or null when one of them does not cover it. */
    private fun disagreement(cell: Int, a: Int, b: Int): Double? {
        val sa = grid.slotOf(cell, a)
        val sb = grid.slotOf(cell, b)
        if (sa < 0 || sb < 0) return null
        val ca = grid.color[cell * grid.slots + sa]
        val cb = grid.color[cell * grid.slots + sb]
        var sum = 0
        for (shift in intArrayOf(16, 8, 0)) sum += abs(((ca shr shift) and 0xFF) - ((cb shr shift) and 0xFF))
        return sum / 3.0
    }

    /** Seam cost between neighbouring cells p (shot a) and q (shot b). */
    private fun seam(p: Int, a: Int, q: Int, b: Int): Double {
        if (a == b || a < 0 || b < 0) return 0.0
        val dp = disagreement(p, a, b)
        val dq = disagreement(q, a, b)
        return when {
            dp != null && dq != null -> dp + dq
            dp != null -> 2 * dp
            dq != null -> 2 * dq
            else -> forcedSeam
        }
    }

    private fun right(cell: Int): Int = (cell / w) * w + (cell % w + 1) % w
    private fun down(cell: Int): Int = if (cell / w + 1 < h) cell + w else -1

    private fun neighbours(cell: Int, out: IntArray): Int {
        val x = cell % w
        val y = cell / w
        var n = 0
        out[n++] = y * w + (x + w - 1) % w
        out[n++] = y * w + (x + 1) % w
        if (y > 0) out[n++] = cell - w
        if (y + 1 < h) out[n++] = cell + w
        return n
    }

    private fun energy(labels: IntArray): Double {
        var e = 0.0
        for (cell in 0 until grid.cells) {
            val l = labels[cell]
            if (l < 0) continue
            e += data(cell, l)
            e += seam(cell, l, right(cell), labels[right(cell)])
            val d = down(cell)
            if (d >= 0) e += seam(cell, l, d, labels[d])
        }
        return e
    }

    /** The best labelling in which every cell either keeps its shot or switches to [alpha]; null if none can switch. */
    private fun expand(labels: IntArray, alpha: Int): IntArray? {
        val node = IntArray(grid.cells) { -1 }
        var count = 0
        for (cell in 0 until grid.cells) if (labels[cell] >= 0 && labels[cell] != alpha && grid.slotOf(cell, alpha) >= 0) node[cell] = count++
        if (count == 0) return null
        val graph = MaxFlow(count + 2, count * 8)
        val source = count
        val sink = count + 1
        val keepCost = DoubleArray(count)
        val switchCost = DoubleArray(count)
        val around = IntArray(4)
        for (cell in 0 until grid.cells) {
            val p = node[cell]
            if (p < 0) continue
            val lp = labels[cell]
            keepCost[p] += data(cell, lp)
            switchCost[p] += data(cell, alpha)
            val n = neighbours(cell, around)
            for (k in 0 until n) {
                val q = around[k]
                val lq = labels[q]
                val nq = node[q]
                if (nq < 0) {
                    // A fixed neighbour only adds to this cell's own costs.
                    keepCost[p] += seam(cell, lp, q, lq)
                    switchCost[p] += seam(cell, alpha, q, lq)
                } else if (q == right(cell) || q == cell + w) {
                    // Pair handled once: E(keep,keep)=A, E(keep,α)=B, E(α,keep)=C, E(α,α)=0.
                    val a = seam(cell, lp, q, lq)
                    val b = seam(cell, lp, q, alpha)
                    val c = seam(cell, alpha, q, lq)
                    addUnary(keepCost, switchCost, p, c - a)
                    addUnary(keepCost, switchCost, nq, -c)
                    val lambda = b + c - a
                    if (lambda > 0) graph.addEdge(p, nq, lambda, 0.0)
                }
            }
        }
        for (p in 0 until count) {
            val shift = min(keepCost[p], switchCost[p])
            // Cut s→p when p switches (pays the switch cost); cut p→t when p keeps its shot.
            if (switchCost[p] - shift > 0) graph.addEdge(source, p, switchCost[p] - shift, 0.0)
            if (keepCost[p] - shift > 0) graph.addEdge(p, sink, keepCost[p] - shift, 0.0)
        }
        graph.maxFlow(source, sink)
        val keep = graph.sourceSide(source)
        val result = labels.copyOf()
        for (cell in 0 until grid.cells) {
            val p = node[cell]
            if (p >= 0 && !keep[p]) result[cell] = alpha
        }
        return result
    }

    /** Adds `coefficient · x` (x = 1 when switching) to a node's unary costs, keeping both non-negative relative. */
    private fun addUnary(keep: DoubleArray, switch: DoubleArray, p: Int, coefficient: Double) {
        if (coefficient > 0) switch[p] += coefficient else keep[p] -= coefficient
    }
}

/** Dinic maximum flow on a sparse graph, with an iterative search so large grids cannot overflow the stack. */
internal class MaxFlow(private val nodes: Int, expectedEdges: Int) {
    private var to = IntArray(expectedEdges * 2)
    private var next = IntArray(expectedEdges * 2)
    private var cap = DoubleArray(expectedEdges * 2)
    private var edges = 0
    private val head = IntArray(nodes) { -1 }
    private val level = IntArray(nodes)
    private val current = IntArray(nodes)

    fun addEdge(u: Int, v: Int, forward: Double, backward: Double) {
        if (edges + 2 > to.size) {
            val size = to.size * 2
            to = to.copyOf(size)
            next = next.copyOf(size)
            cap = cap.copyOf(size)
        }
        to[edges] = v; cap[edges] = forward; next[edges] = head[u]; head[u] = edges++
        to[edges] = u; cap[edges] = backward; next[edges] = head[v]; head[v] = edges++
    }

    fun maxFlow(s: Int, t: Int): Double {
        var flow = 0.0
        val path = IntArray(nodes)
        while (buildLevels(s, t)) {
            head.copyInto(current)
            while (true) {
                val pushed = augment(s, t, path)
                if (pushed <= EPS) break
                flow += pushed
            }
        }
        return flow
    }

    /** Nodes still reachable from [s] in the residual graph: the source side of a minimum cut. */
    fun sourceSide(s: Int): BooleanArray {
        val seen = BooleanArray(nodes)
        val queue = IntArray(nodes)
        var read = 0
        var write = 0
        queue[write++] = s
        seen[s] = true
        while (read < write) {
            val u = queue[read++]
            var e = head[u]
            while (e >= 0) {
                if (cap[e] > EPS && !seen[to[e]]) {
                    seen[to[e]] = true
                    queue[write++] = to[e]
                }
                e = next[e]
            }
        }
        return seen
    }

    private fun buildLevels(s: Int, t: Int): Boolean {
        level.fill(-1)
        val queue = IntArray(nodes)
        var read = 0
        var write = 0
        queue[write++] = s
        level[s] = 0
        while (read < write) {
            val u = queue[read++]
            var e = head[u]
            while (e >= 0) {
                if (cap[e] > EPS && level[to[e]] < 0) {
                    level[to[e]] = level[u] + 1
                    queue[write++] = to[e]
                }
                e = next[e]
            }
        }
        return level[t] >= 0
    }

    /** Finds one path in the level graph from [s] to [t], pushes its bottleneck and returns it (0 when none is left). */
    private fun augment(s: Int, t: Int, path: IntArray): Double {
        var depth = 0
        var u = s
        while (true) {
            if (u == t) {
                var bottleneck = Double.MAX_VALUE
                for (i in 0 until depth) bottleneck = min(bottleneck, cap[path[i]])
                for (i in 0 until depth) {
                    cap[path[i]] -= bottleneck
                    cap[path[i] xor 1] += bottleneck
                }
                return bottleneck
            }
            var advanced = false
            while (current[u] >= 0) {
                val e = current[u]
                val v = to[e]
                if (cap[e] > EPS && level[v] == level[u] + 1) {
                    path[depth++] = e
                    u = v
                    advanced = true
                    break
                }
                current[u] = next[e]
            }
            if (!advanced) {
                if (u == s) return 0.0
                // Dead end: drop the node from this phase and step back past the edge that led here.
                level[u] = -1
                val e = path[--depth]
                u = to[e xor 1]
                current[u] = next[current[u]]
            }
        }
    }

    private companion object {
        const val EPS = 1e-9
    }
}
