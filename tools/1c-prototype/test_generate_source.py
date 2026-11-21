"""Regression checks for the generated Designer metadata type contracts.

The expected names/categories below come from actual Designer exports, not
from the generator's category lists. See the pinned 1Ci-Company/Jet examples
in generate_source.py. XML parsing alone cannot detect a missing platform type.
"""

from pathlib import Path
import tempfile
import unittest
import xml.etree.ElementTree as ET
from uuid import UUID

from generate_source import generate


NAMESPACES = {
    "md": "http://v8.1c.ru/8.3/MDClasses",
    "xr": "http://v8.1c.ru/8.3/xcf/readable",
}


class GeneratedTypeContractTests(unittest.TestCase):
    def setUp(self):
        self.temporary = tempfile.TemporaryDirectory()
        self.addCleanup(self.temporary.cleanup)
        self.source = Path(self.temporary.name) / "source"
        generate(self.source)

    def generated_types(self, relative_path, kind):
        root = ET.parse(self.source / relative_path).getroot()
        return root.findall(f"md:{kind}/md:InternalInfo/xr:GeneratedType", NAMESPACES)

    def test_constant_has_all_three_platform_types(self):
        generated = self.generated_types("Constants/BaseId.xml", "Constant")
        self.assertEqual([
            ("ConstantManager.BaseId", "Manager"),
            ("ConstantValueManager.BaseId", "ValueManager"),
            ("ConstantValueKey.BaseId", "ValueKey"),
        ], [(node.attrib["name"], node.attrib["category"]) for node in generated])
        identifiers = [UUID(node.findtext(f"xr:{field}", namespaces=NAMESPACES))
                       for node in generated for field in ("TypeId", "ValueId")]
        self.assertEqual(6, len(set(identifiers)))
        self.assertNotIn(UUID(int=0), identifiers)

    def test_catalogs_have_all_five_platform_types(self):
        for name in ("Equipment", "Warehouses", "Stock", "Busy"):
            with self.subTest(catalog=name):
                generated = self.generated_types(f"Catalogs/{name}.xml", "Catalog")
                self.assertEqual([
                    (f"CatalogObject.{name}", "Object"),
                    (f"CatalogRef.{name}", "Ref"),
                    (f"CatalogSelection.{name}", "Selection"),
                    (f"CatalogList.{name}", "List"),
                    (f"CatalogManager.{name}", "Manager"),
                ], [(node.attrib["name"], node.attrib["category"]) for node in generated])


if __name__ == "__main__":
    unittest.main()
