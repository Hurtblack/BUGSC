import os
import sys
import unittest

sys.path.insert(0, os.path.dirname(__file__))

import gen_ship_hardpoints


class ShipHardpointParserTest(unittest.TestCase):
    def test_legacy_hardpoint_children_are_supported(self):
        hardpoints = [{
            "type": "Turret",
            "min_size": 3,
            "max_size": 3,
            "children": [{
                "type": "WeaponGun",
                "min_size": 2,
                "max_size": 2,
            }],
        }]

        self.assertEqual(
            {"WeaponGun": [{"min": 2, "max": 2}]},
            gen_ship_hardpoints.collect_weapons(hardpoints),
        )

    def test_current_port_structure_and_sizes_are_supported(self):
        ports = [{
            "type": "MissileLauncher",
            "sizes": {"min": 4, "max": 4},
            "ports": [{
                "type": "WeaponGun",
                "sizes": {"min": 3, "max": 3},
            }],
        }, {
            "type": "WeaponDefensive",
            "sizes": {"min": 1, "max": 1},
            "ports": [],
        }]

        self.assertEqual(
            {
                "WeaponGun": [{"min": 3, "max": 3}],
                "MissileLauncher": [{"min": 4, "max": 4}],
                "WeaponDefensive": [{"min": 1, "max": 1}],
            },
            gen_ship_hardpoints.collect_weapons(ports),
        )


if __name__ == "__main__":
    unittest.main()
