# Copyright (c) 2019, 2026, Oracle and/or its affiliates. All rights reserved.
# DO NOT ALTER OR REMOVE COPYRIGHT NOTICES OR THIS FILE HEADER.
#
# The Universal Permissive License (UPL), Version 1.0
#
# Subject to the condition set forth below, permission is hereby granted to any
# person obtaining a copy of this software, associated documentation and/or
# data (collectively the "Software"), free of charge and under any and all
# copyright rights in the Software, and any and all patent rights owned or
# freely licensable by each licensor hereunder covering either (i) the
# unmodified Software as contributed to or provided by such licensor, or (ii)
# the Larger Works (as defined below), to deal in both
#
# (a) the Software, and
#
# (b) any piece of software and/or hardware listed in the lrgrwrks.txt file if
# one is included with the Software each a "Larger Work" to which the Software
# is contributed by such licensors),
#
# without restriction, including without limitation the rights to copy, create
# derivative works of, display, perform, and distribute the Software and make,
# use, sell, offer for sale, import, export, have made, and have sold the
# Software and the Larger Work(s), and to sublicense the foregoing rights on
# either these or other terms.
#
# This license is subject to the following condition:
#
# The above copyright notice and either this complete permission notice or at a
# minimum a reference to the UPL must be included in all copies or substantial
# portions of the Software.
#
# THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
# IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
# FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
# AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
# LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
# OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
# SOFTWARE.

import sys
from textwrap import dedent
from unittest import skipIf


def assert_raises(err, fn, *args, **kwargs):
    raised = False
    try:
        fn(*args, **kwargs)
    except err:
        raised = True
    assert raised


def test_base():
    A = type('A', (), {})
    assert A.__base__ == object

    class B:
        def ham(self):
            return 'ham%d' % self

    class A(object):
        pass

    class B(dict):
        pass

    class C(A, B):
        pass

    assert C.__base__ == B

    #-----------------------------------------------

    class A(object):
        pass

    class B(object):
        pass

    class C(A, B):
        pass

    assert C.__base__ == A

    C = type('C', (B, int), {'spam': lambda self: 'spam%s' % self})
    assert C.__base__ == int

    #-----------------------------------------------

    class A (object): pass

    class BB (A): pass

    class B(BB): pass

    class C (A):
        __slots__ = ['a']

    class D (B, C): pass

    assert D.__base__ == C

    #-----------------------------------------------

    class A: pass

    class B: pass

    class C(A): pass

    C.__bases__ = (A, B)

    assert C.__bases__ == (A, B)
    assert A.__subclasses__() == [C]
    assert B.__subclasses__() == [C]

    #-----------------------------------------------

    class A: pass

    class B: pass

    class C(A, B): pass

    C.__bases__ == (A, B)
    A.__subclasses__() == [C]
    B.__subclasses__() == [C]

    raised = False
    try:
        C.__bases__ = (int,)
    except TypeError:
        raised = True
    assert raised

    assert C.__bases__ == (A, B)
    assert A.__subclasses__() == [C]
    assert B.__subclasses__() == [C]

    #-----------------------------------------------

#    class A: pass
#
#    class B: pass
#
#    class C: pass
#
#    raised = False
#    try:
#        C.__bases__ = (A, B)
#    except TypeError:
#        raised = True
#    assert raised
#    assert C.__bases__ == [object]


def test_non_type_base_metaclass_conflict_comes_first():
    try:
        type('X', (3,), {})
    except TypeError as e:
        assert str(e).startswith("metaclass conflict")
    else:
        assert False, "TypeError was not raised"


def test_non_type_base_must_be_a_type():
    try:
        type('X', (object(),), {})
    except TypeError as e:
        assert str(e) == "bases must be types"
    else:
        assert False, "TypeError was not raised"


def test_unacceptable_base_type():
    try:
        type('X', (bool,), {})
    except TypeError as e:
        assert str(e) == "type 'bool' is not an acceptable base type"
    else:
        assert False, "TypeError was not raised"


def test_namespace_with_non_string_keys():
    class MyStr(str):
        pass

    A = type('A', (), {
        MyStr("x"): 42
    })
    assert any(type(k) == MyStr for k in A.__dict__.keys())
    assert any(type(k) == MyStr for k in type.__dir__(A))


def test_mro():
    class M(type):
        def mro(cls):
            assert type.mro(cls) == [cls, A, B, object]
            return [cls, B, A, object]

    class A: pass
    class B: pass
    class C(A, B, metaclass = M): pass

    assert C.__mro__ == (C, B, A, object)


def test_dir_sorted():
    class C:
        b = 1
        a = 2

    assert dir(C) == sorted(dir(C))
    assert dir(C()) == sorted(dir(C()))


def test_type_dir_many_string_attributes():
    base_attributes = {f"base_{i}": i for i in range(200)}
    attributes = {f"attribute_{i}": i for i in range(1000)}
    base = type("Base", (), base_attributes)
    cls = type("ManyAttributes", (base,), attributes)
    del cls.attribute_5
    expected = set(base.__dict__) | set(cls.__dict__) | set(object.__dict__)
    assert set(type.__dir__(cls)) == expected
    assert dir(cls) == sorted(expected)


def test_type_dir_custom_mappingproxy_falls_back():
    lookups = []

    class Meta(type):
        @property
        def __dict__(self):
            lookups.append(self)
            return {"custom": 1}

    class C(metaclass=Meta):
        hidden_by_metaclass = 1

    result = type.__dir__(C)
    assert "custom" in result
    assert "hidden_by_metaclass" not in result
    assert lookups == [C]


def test_isinstance_non_type():
    import typing
    assert isinstance(1, typing.AbstractSet) is False


def test_object_new_with_generic_base_and_slots():
    from typing import Generic, TypeVar

    KT = TypeVar("KT")
    VT = TypeVar("VT")

    class Foo(Generic[KT, VT]):
        __slots__ = ("x", "y")

        def __new__(cls, x, y):
            self = super(Foo, cls).__new__(cls)
            self.x = x
            self.y = y
            return self

    foo = Foo(1, 2)
    assert foo.x == 1
    assert foo.y == 2


@skipIf(sys.implementation.name == 'cpython' and sys.version_info[0:2] < (3, 8), "skipping for cPython versions < 3.8")
def test_flags():
    import functools
    import typing

    def testfunction(self):
        """some doc"""
        return self

    TPFLAGS_SEQUENCE = 1 << 5
    TPFLAGS_MAPPING = 1 << 6
    TPFLAGS_HEAPTYPE = 1 << 9
    TPFLAGS_BASETYPE = 1 << 10
    TPFLAGS_HAVE_GC = 1 << 14
    TPFLAGS_METHOD_DESCRIPTOR = 1 << 17
    TPFLAGS_MATCH_SELF = 1 << 22
    TPFLAGS_ITEMS_AT_END = 1 << 23
    TPFLAGS_LONG_SUBCLASS = 1 << 24
    TPFLAGS_LIST_SUBCLASS = 1 << 25
    TPFLAGS_TUPLE_SUBCLASS = 1 << 26
    TPFLAGS_BYTES_SUBCLASS = 1 << 27
    TPFLAGS_UNICODE_SUBCLASS = 1 << 28
    TPFLAGS_DICT_SUBCLASS = 1 << 29
    TPFLAGS_BASE_EXC_SUBCLASS = 1 << 30
    TPFLAGS_TYPE_SUBCLASS = 1 << 31

    cached = functools.lru_cache(1)(testfunction)

    assert typing.Generic.__flags__ & TPFLAGS_HEAPTYPE
    assert object.__flags__ & TPFLAGS_BASETYPE
    assert not slice.__flags__ & TPFLAGS_BASETYPE
    assert type.__flags__ & TPFLAGS_HAVE_GC
    assert list.__flags__ & TPFLAGS_SEQUENCE
    assert list.__flags__ & TPFLAGS_MATCH_SELF
    assert dict.__flags__ & TPFLAGS_MAPPING
    assert BaseException.__flags__ & TPFLAGS_BASE_EXC_SUBCLASS
    assert ValueError.__flags__ & TPFLAGS_BASE_EXC_SUBCLASS
    assert ValueError.__flags__ & TPFLAGS_HAVE_GC
    assert type.__flags__ & TPFLAGS_ITEMS_AT_END
    assert type.__flags__ & TPFLAGS_TYPE_SUBCLASS
    assert not type(repr).__flags__ & TPFLAGS_METHOD_DESCRIPTOR, "masked __flags__ = {}, expected {}".format(type(repr).__flags__ & TPFLAGS_METHOD_DESCRIPTOR, 0)
    assert type(list.append).__flags__ & TPFLAGS_METHOD_DESCRIPTOR, "masked __flags__ = {}, expected {}".format(type(repr).__flags__ & TPFLAGS_METHOD_DESCRIPTOR, TPFLAGS_METHOD_DESCRIPTOR)
    assert type(list.__add__).__flags__ & TPFLAGS_METHOD_DESCRIPTOR, "masked __flags__ = {}, expected {}".format(type(repr).__flags__ & TPFLAGS_METHOD_DESCRIPTOR, TPFLAGS_METHOD_DESCRIPTOR)
    assert type(testfunction).__flags__ & TPFLAGS_METHOD_DESCRIPTOR, "masked __flags__ = {}, expected {}".format(type(repr).__flags__ & TPFLAGS_METHOD_DESCRIPTOR, TPFLAGS_METHOD_DESCRIPTOR)
    assert type(cached).__flags__ & TPFLAGS_METHOD_DESCRIPTOR, "masked __flags__ = {}, expected {}".format(type(repr).__flags__ & TPFLAGS_METHOD_DESCRIPTOR, TPFLAGS_METHOD_DESCRIPTOR)

    class MyInt(int):
        pass

    class MyList(list):
        pass

    class MyTuple(tuple):
        pass

    class MyBytes(bytes):
        pass

    class MyStr(str):
        pass

    class MyDict(dict):
        pass

    for x, flag in [
        (1, TPFLAGS_LONG_SUBCLASS),
        (MyInt(1), TPFLAGS_LONG_SUBCLASS),

        ([1,2], TPFLAGS_LIST_SUBCLASS),
        (MyList([1,2]), TPFLAGS_LIST_SUBCLASS),

        ((1,2), TPFLAGS_TUPLE_SUBCLASS),
        (MyTuple((1,2)), TPFLAGS_TUPLE_SUBCLASS),

        (b"123", TPFLAGS_BYTES_SUBCLASS),
        (MyBytes(b"123"), TPFLAGS_BYTES_SUBCLASS),

        ("123", TPFLAGS_UNICODE_SUBCLASS),
        (MyStr("123"), TPFLAGS_UNICODE_SUBCLASS),

        ({"1":1, "2": 2}, TPFLAGS_DICT_SUBCLASS),
        (MyDict({"1":1, "2": 2}), TPFLAGS_DICT_SUBCLASS),
    ]:
        assert type(x).__flags__ & flag, "masked __flags__ = {}, expected {}".format(type(x).__flags__ & flag, flag)


def test_collection_flags_are_inherited_at_type_creation():
    from abc import ABCMeta

    TPFLAGS_SEQUENCE = 1 << 5
    TPFLAGS_MAPPING = 1 << 6
    collection_flags = TPFLAGS_SEQUENCE | TPFLAGS_MAPPING

    class Sequence(metaclass=ABCMeta):
        __abc_tpflags__ = TPFLAGS_SEQUENCE

    class Mapping(metaclass=ABCMeta):
        __abc_tpflags__ = TPFLAGS_MAPPING

    class SequenceFirst(Sequence, Mapping):
        pass

    class MappingFirst(Mapping, Sequence):
        pass

    class Child(Sequence):
        pass

    class Grandchild(Child):
        pass

    Child.__bases__ = (Mapping,)
    assert SequenceFirst.__flags__ & collection_flags == TPFLAGS_SEQUENCE
    assert MappingFirst.__flags__ & collection_flags == TPFLAGS_MAPPING
    assert Child.__flags__ & collection_flags == TPFLAGS_SEQUENCE
    assert Grandchild.__flags__ & collection_flags == TPFLAGS_SEQUENCE


def test_dict():
    def dict_element_raises(o, err):
        raised = False
        try:
            o['__dict__']
        except err:
            raised = True
        assert raised

    class Base:
        pass

    class Sub(Base):
        pass

    str(type(Base.__dict__['__dict__'])) == "<class 'get_set_desc'>"
    dict_element_raises(Sub.__dict__, KeyError)
    Base().__dict__ == {}
    Sub().__dict__ == {}

    class BaseSlots:
        __slots__ = ['a']

    dict_element_raises(BaseSlots.__dict__, KeyError)
    raised = False
    try:
        BaseSlots().__dict__
    except AttributeError:
        raised = True
    assert raised

    class SubSlots(BaseSlots):
        pass

    str(type(SubSlots.__dict__['__dict__'])) == "<class 'get_set_desc'>"
    assert SubSlots().__dict__ == {}

    class SubSlots(BaseSlots, Base):
        pass

    str(type(SubSlots.__dict__['__dict__'])) == "<class 'get_set_desc'>"
    assert SubSlots().__dict__ == {}


def test_itemsize():
    import types

    assert object.__itemsize__ == 0
    assert list.__itemsize__ == 0
    assert type.__itemsize__ == 40
    assert bytes.__itemsize__ == 1
    assert int.__itemsize__ == 4
    assert bool.__itemsize__ == 4
    assert tuple.__itemsize__ == 8
    assert types.CodeType.__itemsize__ == 2
    assert types.GeneratorType.__itemsize__ == 8
    assert types.CoroutineType.__itemsize__ == 8
    assert types.AsyncGeneratorType.__itemsize__ == 8
    assert types.FrameType.__itemsize__ == 8
    assert memoryview.__itemsize__ == 8
    assert type(sys.version_info).__itemsize__ == 8

    class C: pass
    assert C.__itemsize__ == 0

    class C(tuple): pass
    assert C.__itemsize__ == 8


    raised = False
    try:
        object.__itemsize__ = 1
    except TypeError:
        raised = True
    assert raised

    raised = False
    try:
        C.__itemsize__ = 1
    except AttributeError:
        raised = True
    assert raised

    class C():
        __itemsize__ = 'abc'
    assert C.__itemsize__ == 0

    class C(tuple):
        __itemsize__ = 42
    assert C.__itemsize__ == 8


def test_descr_name_qualname():
    assert float.real.__qualname__ == 'float.real'
    assert float.real.__name__ == 'real'
    class C: __slots__ = ['a']
    assert C.a.__name__ == 'a'
    assert C.a.__qualname__ == 'test_descr_name_qualname.<locals>.C.a'
    raised = False
    try:
        C.a.__qualname__ = 'b'
    except AttributeError:
        raised = True
    assert raised
    raised = False
    try:
        C.a.__name__ = 'b'
    except AttributeError:
        raised = True
    assert raised


def test_cant_set_builtin_attributes():
    raised = False
    try:
        float.__name__ = 'b'
    except TypeError:
        raised = True
    assert raised

    raised = False
    try:
        float.__qualname__ = 'b'
    except TypeError:
        raised = True
    assert raised

    raised = False
    try:
        float.__dictoffset__ = 'b'
    except TypeError:
        raised = True
    assert raised

    raised = False
    try:
        float.__module__ = 'b'
    except TypeError:
        raised = True
    assert raised

    raised = False
    try:
        float.__itemsize__ = 'b'
    except TypeError:
        raised = True
    assert raised

    raised = False
    try:
        float.__basicsize__ = 'b'
    except TypeError:
        raised = True
    assert raised


def test_slots_no_instance_layout_conflict():
    # with slots
    class A(object):
        __slots__ = ("a", "b")

    class B(A):
        pass

    class C(A):
        pass

    raised = False
    try:
        class D(B, C):
            pass
    except TypeError:
        raised = True
    assert not raised

    # without slots
    class A(object):
        pass

    class B(A):
        pass

    class C(A):
        pass

    raised = False
    try:
        class D(B, C):
            pass
    except TypeError:
        raised = True
    assert not raised


def test_call_not_function():
    class Callable:
        __call__ = dict
    assert Callable()(a=1) == {'a': 1}


def test_class_firstlineno():
    def identity(cls):
        return cls

    namespace = {"identity": identity, "__name__": "test_firstlineno"}
    exec("""\

class Plain:
    pass

@identity
@identity
class Decorated:
    pass
""", namespace)

    assert namespace["Plain"].__firstlineno__ == 2
    assert namespace["Decorated"].__firstlineno__ == 5

    namespace["Plain"].__module__ = "elsewhere"
    assert not hasattr(namespace["Plain"], "__firstlineno__")


def test_class_static_attributes():
    class C:
        def f(self, obj):
            self.z = self.a = 42
            self.a = 43
            self.read
            self.augmented += 1
            del self.deleted
            obj.self = 44

            def nested(self):
                self.nested = 45

    assert C.__static_attributes__ == ("a", "nested", "z")


def test_class_static_attributes_nested_classes():
    class Outer:
        def f(self):
            self.outer = 1

        class Inner:
            def f(self):
                self.inner = 2

    assert Outer.__static_attributes__ == ("outer",)
    assert Outer.Inner.__static_attributes__ == ("inner",)


def test_type_alias_module_without_name():
    namespace = {}
    exec("type Alias = int", namespace)
    assert namespace["Alias"].__module__ is None


def test_type_alias_module_with_name():
    namespace = {"__name__": "alias_module"}
    exec("type Alias = int", namespace)
    assert namespace["Alias"].__module__ == "alias_module"


def test_type_alias_module_after_value_evaluation():
    for module_name in (None, "alias_module"):
        for read_module_first in (False, True):
            namespace = {} if module_name is None else {"__name__": module_name}
            exec("type Alias = int", namespace)
            alias = namespace["Alias"]
            if read_module_first:
                assert alias.__module__ == module_name
            assert alias.__value__ is int
            assert alias.__module__ == module_name


def test_type_alias_dataclass_without_module_name():
    namespace = {}
    exec(dedent("""
        from dataclasses import dataclass
        type Alias = int
        @dataclass
        class Example:
            value: Alias
    """), namespace)
    cls = namespace["Example"]
    assert cls(42).value == 42
    assert cls.__doc__ == "Example(value: Alias)"
