/* Generated with the assistance of Anthropic Claude */
package edu.wisc.cameramate.data.local

import java.io.ByteArrayOutputStream

/**
 * Photo Sphere (GPano) XMP for a full equirectangular JPEG, so gallery apps that support 360° photos open it in
 * their panorama viewer. The packet goes in an APP1 segment right after the JPEG's start (and JFIF header, if any).
 */
object PanoramaXmp {
    private const val NAMESPACE = "http://ns.adobe.com/xap/1.0/\u0000"
    private const val MAX_SEGMENT = 0xFFFF

    fun packet(width: Int, height: Int): String =
        "<?xpacket begin=\"\uFEFF\" id=\"W5M0MpCehiHzreSzNTczkc9d\"?>" +
            "<x:xmpmeta xmlns:x=\"adobe:ns:meta/\">" +
            "<rdf:RDF xmlns:rdf=\"http://www.w3.org/1999/02/22-rdf-syntax-ns#\">" +
            "<rdf:Description rdf:about=\"\" xmlns:GPano=\"http://ns.google.com/photos/1.0/panorama/\"" +
            " GPano:ProjectionType=\"equirectangular\"" +
            " GPano:UsePanoramaViewer=\"True\"" +
            " GPano:CroppedAreaImageWidthPixels=\"$width\"" +
            " GPano:CroppedAreaImageHeightPixels=\"$height\"" +
            " GPano:FullPanoWidthPixels=\"$width\"" +
            " GPano:FullPanoHeightPixels=\"$height\"" +
            " GPano:CroppedAreaLeftPixels=\"0\"" +
            " GPano:CroppedAreaTopPixels=\"0\"" +
            " GPano:PoseHeadingDegrees=\"0\"" +
            " GPano:InitialViewHeadingDegrees=\"0\"/>" +
            "</rdf:RDF></x:xmpmeta><?xpacket end=\"w\"?>"

    /** Returns [jpeg] with a GPano XMP segment added. */
    fun insert(jpeg: ByteArray, width: Int, height: Int): ByteArray {
        require(jpeg.size > 4 && jpeg[0] == 0xFF.toByte() && jpeg[1] == 0xD8.toByte()) { "Not a JPEG file." }
        var position = 2
        // Keep a JFIF APP0 header first, as some readers expect it there.
        if (jpeg[2] == 0xFF.toByte() && jpeg[3] == 0xE0.toByte()) position = 4 + segmentLength(jpeg, 4)
        val payload = NAMESPACE.toByteArray(Charsets.ISO_8859_1) + packet(width, height).toByteArray(Charsets.UTF_8)
        val length = payload.size + 2
        require(length <= MAX_SEGMENT) { "The XMP packet is too large." }
        return ByteArrayOutputStream(jpeg.size + length + 2).apply {
            write(jpeg, 0, position)
            write(0xFF)
            write(0xE1)
            write(length shr 8)
            write(length and 0xFF)
            write(payload)
            write(jpeg, position, jpeg.size - position)
        }.toByteArray()
    }

    /** The XMP packet stored in [jpeg], or null; reads segments up to the image data. */
    fun read(jpeg: ByteArray): String? {
        var position = 2
        val namespace = NAMESPACE.toByteArray(Charsets.ISO_8859_1)
        while (position + 4 <= jpeg.size && jpeg[position] == 0xFF.toByte()) {
            val marker = jpeg[position + 1].toInt() and 0xFF
            if (marker == 0xDA || marker == 0xD9) return null
            val length = segmentLength(jpeg, position + 2)
            val start = position + 4
            if (marker == 0xE1 && length - 2 >= namespace.size &&
                jpeg.copyOfRange(start, start + namespace.size).contentEquals(namespace)
            ) {
                return String(jpeg, start + namespace.size, length - 2 - namespace.size, Charsets.UTF_8)
            }
            position += 2 + length
        }
        return null
    }

    private fun segmentLength(jpeg: ByteArray, at: Int): Int = ((jpeg[at].toInt() and 0xFF) shl 8) or (jpeg[at + 1].toInt() and 0xFF)
}
