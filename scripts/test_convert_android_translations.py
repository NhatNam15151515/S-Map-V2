import unittest
import xml.etree.ElementTree as ET

from convert_android_translations import render, resource_name


class AndroidTranslationConverterTest(unittest.TestCase):
    def test_resource_names_are_android_compatible(self):
        self.assertEqual("search_bar_placeholder", resource_name("search_bar_placeholder"))
        self.assertEqual("about_smap", resource_name("aboutSMap"))

    def test_placeholders_are_numbered_and_xml_is_well_formed(self):
        result = render({"greeting": "Hello {}, {}! Don't leave \"yet\"."})
        element = ET.fromstring(result).find("string")

        self.assertIsNotNone(element)
        self.assertEqual('Hello %1$s, %2$s! Don\\\'t leave \\\"yet\\\".', element.text)

    def test_resource_name_collisions_are_rejected(self):
        with self.assertRaisesRegex(ValueError, "Resource name collision"):
            render({"foo-bar": "One", "foo_bar": "Two"})


if __name__ == "__main__":
    unittest.main()
