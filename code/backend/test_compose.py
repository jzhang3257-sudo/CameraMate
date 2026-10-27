# Generated with the assistance of OpenAI Codex
import copy
import unittest
import service


class CompositionTests(unittest.TestCase):
    def setUp(self):
        self.caps = dict(zoomMin=.6, zoomMax=10, zoomCurrent=1,
                         exposureMinEv=-3, exposureMaxEv=3, exposureCurrentEv=0)
        self.plan = dict(version=1, zoomRatio=1.5, exposureEv=-.5,
                         focusPoint=dict(x=.6, y=.4), reason="Focus on the main subject.")

    def test_valid_composition_has_no_post_edit(self):
        self.assertEqual(self.plan, service.validate_composition(self.plan, self.caps))
        self.assertNotIn('image', self.plan)

    def test_device_limits(self):
        for field, value in [('zoomRatio', .5), ('zoomRatio', 11), ('exposureEv', 4)]:
            plan = copy.deepcopy(self.plan)
            plan[field] = value
            with self.assertRaises(ValueError):
                service.validate_composition(plan, self.caps)

    def test_point_types_and_bounds(self):
        for value in [True, '0.5', float('nan'), float('inf'), -.01, 1.01]:
            plan = copy.deepcopy(self.plan)
            plan['focusPoint']['x'] = value
            with self.assertRaises(ValueError):
                service.validate_composition(plan, self.caps)

    def test_rejects_postprocessing_and_unknown_fields(self):
        plan = copy.deepcopy(self.plan)
        plan['image'] = dict(saturation=1.2)
        with self.assertRaises(ValueError):
            service.validate_composition(plan, self.caps)

    def test_precapture_prompt_uses_subject_and_absolute_controls(self):
        text = service.composition_prompt(dict(capabilities=self.caps))
        self.assertIn('BEFORE', text)
        self.assertIn('focusPoint', text)
        self.assertIn('absolute exposureEv', text)
        self.assertNotIn('focusDistanceDiopters=null', text)


if __name__ == '__main__':
    unittest.main()
