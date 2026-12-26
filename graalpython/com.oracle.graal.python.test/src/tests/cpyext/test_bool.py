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

from . import CPyExtTestCase, CPyExtFunction, CPyExtType, unhandled_error_compare


class DummyNonInt():
    pass


class TestNativeBools(CPyExtTestCase):

    @classmethod
    def setUpClass(cls):
        NativeBools = CPyExtType(
            "NativeBools",
            """
            static PyObject *get_true(PyObject *self, PyObject *unused) {
                Py_RETURN_TRUE;
            }
            static PyObject *get_false(PyObject *self, PyObject *unused) {
                Py_RETURN_FALSE;
            }
            static PyObject *check_list(PyObject *self, PyObject *items) {
                if (PyList_GetItem(items, 0) != Py_True || PyList_GetItem(items, 1) != Py_False ||
                    PyList_GetItem(items, 2) == Py_True || PyList_GetItem(items, 3) == Py_False) {
                    Py_RETURN_FALSE;
                }
                Py_RETURN_TRUE;
            }
            """,
            tp_methods="""
            {"get_true", get_true, METH_NOARGS | METH_STATIC, NULL},
            {"get_false", get_false, METH_NOARGS | METH_STATIC, NULL},
            {"check_list", check_list, METH_O | METH_STATIC, NULL}
            """,
        )
        cls.true = NativeBools.get_true()
        cls.false = NativeBools.get_false()
        cls.check_list = NativeBools.check_list

    def test_singleton_identity(self):
        for value, expected in ((self.true, True), (self.false, False)):
            self.assertIs(value, expected)
            self.assertEqual(id(value), id(expected))
            self.assertNotEqual(id(value), id(int(expected)))
        self.assertNotEqual(id(self.true), id(self.false))
        items = [True, False, 1, 0]
        self.assertIs(self.check_list(items), True)
        self.assertIs(items[0], True)
        self.assertIs(items[1], False)
        self.assertIs(self.check_list([self.true, self.false, 1, 0]), True)

    def test_json_native_bools(self):
        import json

        t, f = self.true, self.false
        self.assertEqual(json.dumps([t, f, 1, 0]), '[true, false, 1, 0]')
        self.assertEqual(json.dumps({t: f, f: t}), '{"true": false, "false": true}')
        self.assertEqual(json.dumps({1: 0, 0: 1}), '{"1": 0, "0": 1}')

    def test_serialization(self):
        import marshal
        import pickle

        for codec in (marshal, pickle):
            for value, expected in ((self.true, True), (self.false, False)):
                self.assertIs(codec.loads(codec.dumps(value)), expected)

    def test_ast_constants(self):
        import ast

        for value in (self.true, self.false):
            tree = ast.fix_missing_locations(ast.Expression(ast.Constant(value)))
            self.assertIs(eval(compile(tree, "<test>", "eval")), value)

    def test_bitwise(self):
        self.assertIs(self.true & True, True)
        self.assertIs(False | self.false, False)
        self.assertIs(self.true ^ self.false, True)
        self.assertIs(type(self.true & 1), int)


class TestPyBool(CPyExtTestCase):

    # PyBool_FromLong must return the same pointers as the native singletons.
    test_PyBools_areSingleton = CPyExtFunction(
        lambda args: 1,
        lambda: (
            (1,),
            (0,),
        ),
        callfunction="CheckPyTrue",
        code="""
        static int CheckPyTrue(int flag) {
            if (flag) {
                return PyBool_FromLong(flag) == Py_True;
            } else {
                return PyBool_FromLong(flag) == Py_False;
            }
        }
        """,
        resultspec="i",
        argspec="i",
        arguments=["int flag"],
    )

    test_PyBool_Check = CPyExtFunction(
        lambda args: isinstance(args[0], bool),
        lambda: (
            (0,), 
            (1,), 
            (True,), 
            (False,), 
            (-1,), 
            (0xffffffff,),
            (0xfffffffffffffffffffffff,),
            ("hello",),
            (DummyNonInt(),),
        ),
        resultspec="i",
        argspec='O',
        arguments=["PyObject* o"],
        cmpfunc=unhandled_error_compare
    )
