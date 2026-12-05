"""Helpers for minimally editing the inherited binary Android manifest."""
from axml import Element, NO_ENTRY, TYPE_STRING


def closing_index_map(xml):
    stack, result = [], {}
    for index, node in enumerate(xml.nodes):
        if isinstance(node, Element):
            if node.closing:
                if stack: result[stack.pop()] = index
            else:
                stack.append(index)
    return result


def set_plain_attr(xml, element, name, value):
    for attr in element.attributes:
        if xml.s(attr.name) == name and attr.ns == NO_ENTRY:
            idx = xml.si(value)
            attr.raw_value = idx
            attr.data_type = TYPE_STRING
            attr.data = idx
            return
    raise ValueError('Missing attribute: ' + name)


def repoint_strings(xml, mapping):
    for node in xml.nodes:
        if not isinstance(node, Element) or node.closing: continue
        for attribute in node.attributes:
            if attribute.raw_value == NO_ENTRY: continue
            text = xml.s(attribute.raw_value)
            if text in mapping:
                index = xml.si(mapping[text])
                attribute.raw_value = index
                attribute.data = index
