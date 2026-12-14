# Copyright (c) 2018, 2026, Oracle and/or its affiliates. All rights reserved.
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

from . import CPyExtTestCase, CPyExtFunction, CPyExtType, assert_raises, CPyExtHeapType


class DummyClass():
    def foo(self):
        return 0


DummyInstance = DummyClass()


class TestClassobject(CPyExtTestCase):
    testmod = type(sys)("foo")

    test_PyMethod_Function = CPyExtFunction(
        lambda args: args[0].__func__,
        lambda: (
            (
                DummyClass().foo,
            ),
        ),
        resultspec="O",
        argspec="O",
        arguments=["PyObject* func"],
    )

    test_PyMethod_Self = CPyExtFunction(
        lambda args: args[0].__self__,
        lambda: (
            (
                DummyInstance.foo,
            ),
        ),
        resultspec="O",
        argspec="O",
        arguments=["PyObject* func"],
    )

    def test_name_qualname(self):
        TypeWithName = CPyExtType('TypeWithName')
        assert TypeWithName.__name__ == 'TypeWithName'
        assert TypeWithName.__qualname__ == 'TypeWithName'
        assert_raises(TypeError, setattr, '__name__', TypeWithName, "foo")
        assert_raises(TypeError, setattr, '__qualname__', TypeWithName, "foo")

        HeapTypeWithName = CPyExtHeapType('HeapTypeWithName')
        assert HeapTypeWithName.__name__ == 'HeapTypeWithName'
        assert HeapTypeWithName.__qualname__ == 'HeapTypeWithName'
        HeapTypeWithName.__name__ = 'HeapTypeWithNameRenamed'
        assert HeapTypeWithName.__name__ == 'HeapTypeWithNameRenamed'
        HeapTypeWithName.__qualname__ = 'foo.HeapTypeWithNameRenamed'
        assert HeapTypeWithName.__qualname__ == 'foo.HeapTypeWithNameRenamed'

        DottedModuleType = CPyExtHeapType(
            'DottedModuleType',
            ready_code='spec.name = "pkg.mod.DottedModuleType";',
            slots=[
                '{Py_tp_doc, (void *)"DottedModuleType($self, /)\\n--\\n\\nReturn dotted module type metadata."}',
            ],
        )
        assert DottedModuleType.__name__ == 'DottedModuleType'
        assert DottedModuleType.__module__ == 'pkg.mod'
        assert DottedModuleType.__doc__ == 'Return dotted module type metadata.'

    def test_type_name_apis(self):
        import decimal
        import io
        Names = _native_type_name_reader()

        class Example:
            pass

        for cls in (Example, int, type(None), io.TextIOWrapper, decimal.Decimal, decimal.Context):
            expected = (cls.__name__, cls.__qualname__, cls.__module__)
            for kind, value in enumerate(expected):
                same, first, second = Names.read(cls, kind)
                if sys.implementation.name == 'graalpy':
                    assert same, (cls, kind)
                assert first == second == value
            module, qualified = expected[2], expected[1]
            for kind, separator in ((3, '.'), (4, ':')):
                if not cls.__flags__ & (1 << 9):
                    separator = '.'
                full = qualified if module in ('builtins', '__main__') else module + separator + qualified
                same, first, second = Names.read(cls, kind)
                if kind == 3 and sys.implementation.name == 'graalpy':
                    assert same, (cls, kind)
                assert first == second == full

    def test_type_name_apis_mutation(self):
        Names = _native_type_name_reader()

        class Example:
            pass

        Example.__module__ = 'first_module'
        Example.__qualname__ = 'First'
        assert Names.read(Example, 3)[1] == 'first_module.First'
        for attribute, kind, value in (('__name__', 0, 'Renamed'), ('__qualname__', 1, 'Outer.Renamed')):
            previous = getattr(Example, attribute)
            same, first, second = Names.read(Example, kind, lambda: setattr(Example, attribute, value))
            assert not same and first == previous and second == value
            assert Names.tp_name_matches(Example, Example.__name__)
        assert Names.read(Example, 3)[1] == 'first_module.Outer.Renamed'
        same, first, second = Names.read(Example, 3, lambda: Names.module_dict(Example, 'second_module'))
        assert not same
        assert first == 'first_module.Outer.Renamed'
        assert second == 'second_module.Outer.Renamed'
        assert Names.read(Example, 4)[1] == 'second_module:Outer.Renamed'
        assert Example.__module__ == 'second_module'

    def test_type_name_apis_module_values(self):
        import gc
        Names = _native_type_name_reader()

        class Example:
            pass

        Example.__qualname__ = 'Outer.Example'
        for module in ('builtins', '__main__', None, object(), NotImplemented):
            Example.__module__ = module
            assert Names.matches_qualname(Example)
            returned = Names.read(Example, 2)[1]
            assert returned == module
            if not isinstance(module, str):
                assert returned is module
            for kind in (3, 4):
                same, first, second = Names.read(Example, kind, gc.collect)
                if kind == 3:
                    assert same
                assert first == second == 'Outer.Example'

        class ModuleName(str):
            def __str__(self):
                raise AssertionError('must use the string value')

        module = ModuleName('package')
        Example.__module__ = module
        assert Names.read(Example, 2)[1] is module
        assert Names.read(Example, 3)[1] == 'package.Outer.Example'
        same, first, second = Names.read(Example, 3, gc.collect)
        assert first == second == 'package.Outer.Example'
        if sys.implementation.name == 'graalpy':
            assert same
        Names.module_dict(Example)
        for kind in (2, 3, 4):
            assert_raises(AttributeError, Names.read, Example, kind)
        Names.module_dict(Example, 'restored')
        assert Names.read(Example, 3)[1] == 'restored.Outer.Example'

    def test_type_name_apis_ignore_metaclass_lookup(self):
        Names = _native_type_name_reader()

        class Meta(type):
            def __getattribute__(cls, name):
                if name in ('__name__', '__qualname__', '__module__'):
                    raise AssertionError('type C API must bypass attribute overrides')
                return super().__getattribute__(name)

        try:
            class Example(metaclass=Meta):
                pass

            Example.__qualname__ = 'Outer.Example'
            Example.__module__ = 'package'
            expected_names = ('Example', 'Outer.Example', 'package', 'package.Outer.Example', 'package:Outer.Example')
            for kind, expected in enumerate(expected_names):
                assert Names.read(Example, kind)[1] == expected
        finally:
            # Other tests inspect metadata of classes retained in object.__subclasses__().
            del Meta.__getattribute__

    def test_type_name_apis_native_types(self):
        Names = _native_type_name_reader()
        Heap = CPyExtHeapType('NativeHeapNames')
        Heap.__qualname__ = 'Outer.Native'
        Heap.__module__ = 'package'
        assert Names.read(Heap, 0)[1] == 'NativeHeapNames'
        assert Names.read(Heap, 1)[1] == 'Outer.Native'
        assert Names.read(Heap, 2)[1] == 'package'
        assert Names.read(Heap, 3)[1] == 'package.Outer.Native'
        assert Names.read(Heap, 4)[1] == 'package:Outer.Native'

        class Name(str):
            def __str__(self):
                raise AssertionError('must use the string value')

        qualified = Name('Outer.Native')
        Heap.__qualname__ = qualified
        qualified = Names.read(Heap, 1)[1]
        for module in ('builtins', '__main__', None, NotImplemented):
            Names.module_dict(Heap, module)
            returned = Names.read(Heap, 2)[1]
            assert returned == module
            if not isinstance(module, str):
                assert returned is module
            for kind in (3, 4):
                returned = Names.read(Heap, kind)[1]
                assert returned == qualified
                if kind == 3:
                    assert returned is qualified
        Names.module_dict(Heap, Name('other_package'))
        assert Names.read(Heap, 3)[1] == 'other_package.Outer.Native'
        assert Names.read(Heap, 4)[1] == 'other_package:Outer.Native'
        Names.module_dict(Heap)
        for kind in (2, 3, 4):
            assert_raises(AttributeError, Names.read, Heap, kind)

        Static = CPyExtType('NativeStaticNames', tp_name='package.Outer.Native')
        assert Names.read(Static, 0)[1] == 'Native'
        assert Names.read(Static, 1)[1] == 'Native'
        assert Names.read(Static, 2)[1] == 'package.Outer'
        # Native static types derive the full name from tp_name, independent of the separator.
        assert Names.read(Static, 3)[1] == Names.read(Static, 4)[1] == 'package.Outer.Native'
        Unqualified = CPyExtType('UnqualifiedNativeStaticNames', tp_name='Unqualified')
        assert Names.read(Unqualified, 2)[1] == 'builtins'
        assert Names.read(Unqualified, 3)[1] == Names.read(Unqualified, 4)[1] == 'Unqualified'

    def test_native_type_name_slices(self):
        Names = _native_type_name_reader()
        for index, (tp_name, name, module) in enumerate((
            ('páckage.外側.Nämé', 'Nämé', 'páckage.外側'),
            ('Nämé', 'Nämé', 'builtins'),
            ('.Native', 'Native', ''),
            ('package.', '', 'package'),
        )):
            Static = CPyExtType(f'NativeNameSlice{index}', tp_name=tp_name)
            assert Static.__name__ == name
            assert Static.__qualname__ == name
            assert Static.__module__ == module
            assert Names.read(Static, 0)[1] == name
            assert Names.read(Static, 1)[1] == name
            assert Names.read(Static, 2)[1] == module
            assert Names.read(Static, 3)[1] == Names.read(Static, 4)[1] == tp_name


def _native_type_name_reader():
    return CPyExtType('NativeTypeNameReader', r'''
        static PyObject *read_name(PyObject *type, int kind) {
            switch (kind) {
                case 0: return PyType_GetName((PyTypeObject *)type);
                case 1: return PyType_GetQualName((PyTypeObject *)type);
                case 2: return PyType_GetModuleName((PyTypeObject *)type);
                case 3: return PyType_GetFullyQualifiedName((PyTypeObject *)type);
                case 4: return PyUnicode_FromFormat("%#N", (PyTypeObject *)type);
                default: PyErr_SetString(PyExc_ValueError, "invalid name kind"); return NULL;
            }
        }
        static PyObject *read_names(PyObject *unused, PyObject *args) {
            PyObject *type, *callback = Py_None;
            int kind;
            if (!PyArg_ParseTuple(args, "Oi|O", &type, &kind, &callback)) {
                return NULL;
            }
            PyObject *first = read_name(type, kind);
            if (first == NULL) return NULL;
            if (callback != Py_None) {
                PyObject *result = PyObject_CallNoArgs(callback);
                if (result == NULL) { Py_DECREF(first); return NULL; }
                Py_DECREF(result);
            }
            PyObject *second = read_name(type, kind);
            if (second == NULL) { Py_DECREF(first); return NULL; }
            PyObject *result = Py_BuildValue("(iOO)", first == second, first, second);
            Py_DECREF(first);
            Py_DECREF(second);
            return result;
        }
        static PyObject *module_dict(PyObject *unused, PyObject *args) {
            PyObject *type, *value = NULL;
            if (!PyArg_ParseTuple(args, "O|O", &type, &value)) return NULL;
            PyObject *dict = PyType_GetDict((PyTypeObject *)type);
            if (dict == NULL) return NULL;
            int result = value == NULL
                ? PyDict_DelItemString(dict, "__module__")
                : PyDict_SetItemString(dict, "__module__", value);
            Py_DECREF(dict);
            if (result < 0) return NULL;
            Py_RETURN_NONE;
        }
        static PyObject *tp_name_matches(PyObject *unused, PyObject *args) {
            PyTypeObject *type;
            const char *expected;
            if (!PyArg_ParseTuple(args, "Os", &type, &expected)) return NULL;
            return PyBool_FromLong(strcmp(type->tp_name, expected) == 0);
        }
        static PyObject *matches_qualname(PyObject *unused, PyObject *type) {
            PyObject *full = PyType_GetFullyQualifiedName((PyTypeObject *)type);
            if (full == NULL) return NULL;
            PyObject *qualified = PyType_GetQualName((PyTypeObject *)type);
            if (qualified == NULL) { Py_DECREF(full); return NULL; }
            int same = full == qualified;
            Py_DECREF(full);
            Py_DECREF(qualified);
            return PyBool_FromLong(same);
        }
    ''', tp_methods='''
        {"read", (PyCFunction)read_names, METH_VARARGS | METH_STATIC, ""},
        {"module_dict", (PyCFunction)module_dict, METH_VARARGS | METH_STATIC, ""},
        {"tp_name_matches", (PyCFunction)tp_name_matches, METH_VARARGS | METH_STATIC, ""},
        {"matches_qualname", (PyCFunction)matches_qualname, METH_O | METH_STATIC, ""}
    ''')
