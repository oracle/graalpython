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
import codecs
import gc
import locale
import re
import sys
import os
import unittest

from . import CPyExtType, CPyExtTestCase, CPyExtFunction, unhandled_error_compare, GRAALPYTHON, CPyExtFunctionOutVars, \
    is_native_object

from test.support import os_helper

def _reference_fromobject(args):
    if isinstance(args[0], str):
        return str(args[0])
    raise TypeError("Can't convert '%s' object to str implicitly" % type(args[0]).__name__)


def _reference_intern(args):
    return sys.intern(args[0])


def _reference_findchar(args):
    string = args[0]
    char = chr(args[1])
    start = args[2]
    end = args[3]
    direction = args[4]
    if sys.version_info.minor < 7 and end >= len(string):
        return -1
    if not isinstance(string, str):
        return -1
    if direction == 1:
        return string.find(char, start, end)
    elif direction == -1:
        return string.rfind(char, start, end)


def _reference_unicode_escape(args):
    import _codecs
    return _codecs.unicode_escape_encode(args[0])[0]


def _reference_unicode_new(args):
    expected = args[3]
    if isinstance(expected, type) and issubclass(expected, BaseException):
        raise expected()
    return expected


def _reference_fromformat(args):
    fmt = args[0]
    fmt_args = args[1:]
    # replace specifiers
    for s in ["%ld", "%li", "%lu", "%lld", "%lli", "%llu"]:
        fmt = fmt.replace(s, "%d")
    return fmt % fmt_args


def _reference_readchar(args):
    s = args[0]
    i = args[1]
    if i < 0:
        # just ensure that it is out of bounds
        i = len(s) + 1
    return ord(s[i])


def _reference_contains(args):
    if not isinstance(args[0], str) or not isinstance(args[1], str):
        raise TypeError
    return args[1] in args[0]


def _reference_compare(args):
    if not isinstance(args[0], str) or not isinstance(args[1], str):
        raise TypeError

    if args[0] == args[1]:
        return 0
    elif args[0] < args[1]:
        return -1
    else:
        return 1


def _reference_equal_to_utf8(args):
    left, right = args
    right = right.split(b'\0', 1)[0]
    try:
        return int(left.encode() == right)
    except UnicodeEncodeError:
        return 0


def _reference_equal_to_utf8_and_size(args):
    left, right = args
    try:
        return int(left.encode() == right)
    except UnicodeEncodeError:
        return 0


def _reference_as_encoded_string(args):
    if not isinstance(args[0], str):
        raise TypeError

    s = args[0]
    encoding = args[1]
    errors = args[2]
    return s.encode(encoding, errors)


_codecs_module = None


def _reference_as_unicode_escape_string(args):
    if not isinstance(args[0], str):
        raise TypeError
    global _codecs_module
    if not _codecs_module:
        import _codecs as _codecs_module
    return _codecs_module.unicode_escape_encode(args[0])[0]


def _reference_tailmatch(args):
    if not isinstance(args[0], str) or not isinstance(args[1], str):
        raise TypeError

    s = args[0]
    substr = args[1]
    start = args[2]
    end = args[3]
    direction = args[4]
    if direction > 0:
        return 1 if s[start:end].endswith(substr) else 0
    return 1 if s[start:end].startswith(substr) else 0


def _reference_find(args):
    s, sub, start, end, direction = args
    if direction > 0:
        return s.find(sub, start, end)
    else:
        return s.rfind(sub, start, end)


def _reference_data(args):
    s = args[0]
    max_cp = max(map(ord, s))
    if max_cp <= 0xFF:
        return s.encode('latin-1')
    elif max_cp <= 0xFFFF:
        return s.encode('utf-16-le' if sys.byteorder == 'little' else 'utf-16-be')
    else:
        return s.encode('utf-32-le' if sys.byteorder == 'little' else 'utf-32-be')


def _decoder_for_utf16(byteorder):
    if byteorder == 0:
        return codecs.utf_16_decode
    elif byteorder < 0:
        return codecs.utf_16_le_decode
    else:
        return codecs.utf_16_be_decode


class CustomString(str):
    pass


class Dummy():
    pass


class Displayable:
    def __str__(self):
        return 'str: 文字列'

    def __repr__(self):
        return 'repr: 文字列'


class BrokenDisplayable:
    def __str__(self):
        raise NotImplementedError

    def __repr__(self):
        raise NotImplementedError


def compare_ptr_string(x, y):
    if isinstance(x, str) and isinstance(y, str):
        x = re.sub(r'0x[0-9a-fA-F]+', '0xPLACEHOLDER', x)
        y = re.sub(r'0x[0-9a-fA-F]+', '0xPLACEHOLDER', y)
    return unhandled_error_compare(x, y)


def gen_intern_args():
    args = (
        ("some text",),
    )
    if GRAALPYTHON:
        import copy
        return copy.copy(args)
    else:
        return args


UnicodeSubclass = CPyExtType(
    "UnicodeSubclass",
    '',
    struct_base='PyUnicodeObject base;',
    tp_base='&PyUnicode_Type',
    tp_new='0',
    tp_alloc='0',
    tp_free='0',
)


class TestPyUnicode(CPyExtTestCase):

    test_PyUnicode_FromObject = CPyExtFunction(
        _reference_fromobject,
        lambda: (
            ("hello",),
            (CustomString(),),
            (b"hello",),
            (Dummy(),),
            (str,),
            (UnicodeSubclass("asdf"),),
        ),
        resultspec="O",
        argspec='O',
        arguments=["PyObject* v"],
        cmpfunc=unhandled_error_compare
    )

    test_PyUnicode_FromStringAndSize = CPyExtFunction(
        lambda args: args[0][:args[1]],
        lambda: (
            ("hello", 3),
            ("hello", 5),
        ),
        resultspec="O",
        argspec='sn',
        arguments=["char* v", "Py_ssize_t n"],
        cmpfunc=unhandled_error_compare
    )

    test_PyUnicode_FromFormat0 = CPyExtFunction(
        lambda args: args[0].replace('%%', '%'),
        lambda: (
            ("hello, world!",),
            ("<%%>",),
        ),
        code="""PyObject* wrap_PyUnicode_FromFormat0(char* fmt) {
            return PyUnicode_FromFormat(fmt);
        }
        """,
        resultspec="O",
        argspec='s',
        arguments=["char* fmt"],
        callfunction="wrap_PyUnicode_FromFormat0",
        cmpfunc=unhandled_error_compare
    )

    test_PyUnicode_FromFormat_c = CPyExtFunction(
        _reference_fromformat,
        lambda: (
            ("char %c\n", ord('x')),
        ) + ((("char %c\n", ord('あ')),) if 'GRAALPY_NATIVE_DEBUG_BUILD' not in os.environ else ()), # GR-72220
        resultspec="O",
        argspec='si',
        arguments=["char* fmt", "int c"],
        callfunction="PyUnicode_FromFormat",
        cmpfunc=unhandled_error_compare
    )

    test_PyUnicode_FromFormat_U = CPyExtFunction(
        lambda args: f'obj({args[1]})',
        lambda: (
            ("obj(%U)", "str"),
        ),
        resultspec="O",
        argspec='sO',
        arguments=["char* fmt", "PyObject* obj"],
        callfunction="PyUnicode_FromFormat",
        cmpfunc=unhandled_error_compare
    )

    test_PyUnicode_FromFormat_V = CPyExtFunction(
        lambda args: f'obj({args[1] or args[2]})',
        lambda: (
            ("obj(%V)", "str", "fallback"),
            ("obj(%V)", None, "fallback"),
        ),
        code="""PyObject* wrap_PyUnicode_FromFormat_V(char* fmt, PyObject* obj, char* fallback) {
            if (obj == Py_None)
                obj = NULL;
            return PyUnicode_FromFormat(fmt, obj, fallback);
        }
        """,
        resultspec="O",
        argspec='sOs',
        arguments=["char* fmt", "PyObject* obj", "char* fallback"],
        callfunction="wrap_PyUnicode_FromFormat_V",
        cmpfunc=unhandled_error_compare
    )

    test_PyUnicode_FromFormat_S = CPyExtFunction(
        lambda args: f'obj({args[1]})',
        lambda: (
            ("obj(%S)", "str"),
            ("obj(%S)", BrokenDisplayable()),
        ) + ((("obj(%S)", Displayable()),) if 'GRAALPY_NATIVE_DEBUG_BUILD' not in os.environ else ()), # GR-72220
        resultspec="O",
        argspec='sO',
        arguments=["char* fmt", "PyObject* obj"],
        callfunction="PyUnicode_FromFormat",
        cmpfunc=unhandled_error_compare
    )

    test_PyUnicode_FromFormat_R = CPyExtFunction(
        lambda args: f'obj({args[1]!r})',
        lambda: (
            ("obj(%R)", "str"),
            ("obj(%R)", BrokenDisplayable()),
        ) + ((("obj(%R)", Displayable()),) if 'GRAALPY_NATIVE_DEBUG_BUILD' not in os.environ else ()), # GR-72220
        resultspec="O",
        argspec='sO',
        arguments=["char* fmt", "PyObject* obj"],
        callfunction="PyUnicode_FromFormat",
        cmpfunc=unhandled_error_compare
    )

    test_PyUnicode_FromFormat_A = CPyExtFunction(
        lambda args: f'obj({args[1]!a})',
        lambda: (
            ("obj(%A)", "str"),
            ("obj(%A)", Displayable()),
            ("obj(%A)", BrokenDisplayable()),
        ),
        resultspec="O",
        argspec='sO',
        arguments=["char* fmt", "PyObject* obj"],
        callfunction="PyUnicode_FromFormat",
        cmpfunc=unhandled_error_compare
    )

    test_PyUnicode_FromFormat_p = CPyExtFunction(
        lambda args: "ptr(0xdeadbeef)",
        lambda: (
            ("ptr(%p)", object()),
        ),
        resultspec="O",
        argspec='sO',
        arguments=["char* fmt", "PyObject* obj"],
        callfunction="PyUnicode_FromFormat",
        cmpfunc=compare_ptr_string
    )

    test_PyUnicode_FromFormat4 = CPyExtFunction(
        _reference_fromformat,
        lambda: (
            ("word0: %s; word1: %s; int: %d; long long: %lld", "hello", "world", 1234, 1234),
            ("word0: %s; word1: %s; int: %d; long long: %lld", "hello", "world", 1234, (1 << 44) + 123),
        ),
        code="typedef long long longlong_t;",
        resultspec="O",
        argspec='sssiL',
        arguments=["char* fmt", "char* arg0", "char* arg1", "int n", "longlong_t l"],
        callfunction="PyUnicode_FromFormat",
        cmpfunc=unhandled_error_compare
    )

    test_PyUnicode_GetLength = CPyExtFunction(
        lambda args: len(args[0]),
        lambda: (
            ("hello",),
            ("world",),
            ("this is a longer text also cöntaining weird Ümläuts",),
            (UnicodeSubclass("asdf"),),
        ),
        resultspec="n",
        argspec='O',
        arguments=["PyObject* v"],
        cmpfunc=unhandled_error_compare
    )

    test_PyUnicode_Concat = CPyExtFunction(
        lambda args: args[0] + args[1],
        lambda: (
            ("hello", ", world"),
            ("", "world"),
            ("this is a longer text also cöntaining weird Ümläuts", ""),
            (UnicodeSubclass("asdf"), "gh"),
        ),
        resultspec="O",
        argspec='OO',
        arguments=["PyObject* left", "PyObject* right"],
        cmpfunc=unhandled_error_compare
    )

    test_PyUnicode_FromEncodedObject = CPyExtFunction(
        lambda args: bytes(args[0]).decode(args[1], args[2]),
        lambda: (
            (b"hello", "ascii", "strict"),
            ("hellö".encode(), "ascii", "strict"),
            ("hellö".encode(), "ascii", "ignore"),
            ("hellö".encode(), "ascii", "replace"),
            ("hellö".encode(), "utf-8", "strict"),
            ("hellö".encode(), "utf-8", "blah"),
            (memoryview(b"hello"), "ascii", "strict"),
            (memoryview(b'hell\xc3\xb6'), "utf-8", "strict"),
            (memoryview(b'hell\xc3\xb6'), "ascii", "strict"),
        ),
        resultspec="O",
        argspec='Oss',
        arguments=["PyObject* o", "char* encoding", "char* errors"],
        cmpfunc=unhandled_error_compare
    )

    test_PyUnicode_InternInPlace = CPyExtFunction(
        _reference_intern,
        gen_intern_args,
        code="""PyObject* wrap_PyUnicode_InternInPlace(PyObject* s) {
            Py_INCREF(s); // We must own the argument to PyUnicode_InternInPlace
            PyObject *result = s;
            PyUnicode_InternInPlace(&result);
            return result;
        }
        """,
        resultspec="O",
        argspec='O',
        arguments=["PyObject* s"],
        callfunction="wrap_PyUnicode_InternInPlace",
        cmpfunc=unhandled_error_compare
    )

    test_PyUnicode_InternFromString = CPyExtFunction(
        _reference_intern,
        gen_intern_args,
        resultspec="O",
        argspec='s',
        arguments=["char* s"],
        cmpfunc=unhandled_error_compare
    )

    test_PyUnicode_AsUTF8 = CPyExtFunction(
        lambda args: args[0],
        lambda: (
            ("hello",),
            ("hellö",),
            (UnicodeSubclass("asdf"),),
        ),
        resultspec="s",
        argspec='O',
        arguments=["PyObject* s"],
        cmpfunc=unhandled_error_compare
    )

    test_PyUnicode_AsUTF8String = CPyExtFunction(
        lambda args: args[0].encode("utf-8"),
        lambda: (
            ("hello",),
            ("hellö",),
            (UnicodeSubclass("asdf"),),
            (UnicodeSubclass("žluťoučký kůň"),),
        ),
        resultspec="O",
        argspec='O',
        arguments=["PyObject* s"],
        cmpfunc=unhandled_error_compare
    )

    test_PyUnicode_AsUTF8AndSize = CPyExtFunctionOutVars(
        lambda args: (s := args[0].encode("utf-8"), len(s)),
        lambda: (
            ("hello",),
            ("hellö",),
            (UnicodeSubclass("asdf"),),
            (UnicodeSubclass("žluťoučký kůň"),),
        ),
        resultspec="yn",
        resulttype='const char*',
        argspec='O',
        arguments=["PyObject* s"],
        resultvars=["Py_ssize_t size"],
        cmpfunc=unhandled_error_compare
    )

    test_PyUnicode_DecodeUTF32 = CPyExtFunction(
        lambda args: args[1],
        lambda: (
            # UTF32-LE codepoint for 'hello'
            (b"\x68\x00\x00\x00\x65\x00\x00\x00\x6c\x00\x00\x00\x6c\x00\x00\x00\x6f\x00\x00\x00", "hello"),
            # UTF-32 codepoint for 'hellö'
            (b"\x68\x00\x00\x00\x65\x00\x00\x00\x6c\x00\x00\x00\x6c\x00\x00\x00\xf6\x00\x00\x00", "hellö"),
        ),
        code="""PyObject* wrap_PyUnicode_DecodeUTF32(PyObject* bytesObj, PyObject* expected) {
            int byteorder = -1;
            Py_ssize_t n = PyObject_Length(bytesObj);
            char* bytes = PyBytes_AsString(bytesObj);
            PyObject* result = PyUnicode_DecodeUTF32(bytes, n, NULL, &byteorder);
            return result;
        }
        """,
        resultspec="O",
        argspec='OO',
        arguments=["PyObject* strObj", "PyObject* expected"],
        callfunction="wrap_PyUnicode_DecodeUTF32",
        cmpfunc=unhandled_error_compare
    )

    test_PyUnicode_DecodeUTF8 = CPyExtFunction(
        lambda args: args[0].decode('utf-8', errors=args[1].decode('ascii')),
        lambda: (
            ('skål'.encode('utf-8'), b'strict'),
            (b'\xc3', b'strict'),
            (b'\xa5l', b'strict'),
            (b'\xc3', b'replace'),
            (b'\xa5l', b'replace'),
        ),
        resultspec="O",
        argspec='y#y',
        arguments=["char* bytes", "Py_ssize_t size", "char* errors"],
        cmpfunc=unhandled_error_compare
    )

    test_PyUnicode_DecodeUTF8Stateful = CPyExtFunction(
        lambda args: codecs.utf_8_decode(args[0], args[1].decode('ascii'), False),
        lambda: (
            ('skål'.encode('utf-8'), b'strict'),
            (b'\xc3', b'strict'),
            (b'\xa5l', b'strict'),
            (b'\xc3', b'replace'),
            (b'\xa5l', b'replace'),
        ),
        code='''
            PyObject* wrap_PyUnicode_DecodeUTF8Stateful(const char* bytes, Py_ssize_t size, const char* errors) {
                Py_ssize_t consumed = 0;
                PyObject* res = PyUnicode_DecodeUTF8Stateful(bytes, size, errors, &consumed);
                if (!res)
                    return NULL;
                return Py_BuildValue("On", res, consumed);
            }
        ''',
        callfunction="wrap_PyUnicode_DecodeUTF8Stateful",
        resultspec="O",
        argspec='y#y',
        arguments=["char* bytes", "Py_ssize_t size", "char* errors"],
        cmpfunc=unhandled_error_compare
    )

    test_PyUnicode_DecodeUTF16 = CPyExtFunction(
        lambda args: _decoder_for_utf16(args[2])(args[0], args[1].decode('ascii'), True)[0],
        lambda: (
            ('skål'.encode('utf-16'), b'strict', 0),
            ('skål'.encode('utf-16-le'), b'strict', -1),
            ('skål'.encode('utf-16-be'), b'strict', 1),
            (b'a', b'strict', 0),
            (b'=\xd8', b'strict', 0),
            (b'\x02\xde', b'strict', 0),
            (b'\x02\xde', b'replace', 0),
        ),
        code='''
            PyObject* wrap_PyUnicode_DecodeUTF16(const char* bytes, Py_ssize_t size, const char* errors, int byteorder) {
                return PyUnicode_DecodeUTF16(bytes, size, errors, &byteorder);
            }
        ''',
        callfunction="wrap_PyUnicode_DecodeUTF16",
        resultspec="O",
        argspec='y#yi',
        arguments=["char* bytes", "Py_ssize_t size", "char* errors", "int byteorder"],
        cmpfunc=unhandled_error_compare
    )

    test_PyUnicode_DecodeUTF16Stateful = CPyExtFunction(
        lambda args: _decoder_for_utf16(args[2])(args[0], args[1].decode('ascii'), False),
        lambda: (
            ('skål'.encode('utf-16'), b'strict', 0),
            ('skål'.encode('utf-16-le'), b'strict', -1),
            ('skål'.encode('utf-16-be'), b'strict', 1),
            (b'a', b'strict', 0),
            (b'=\xd8', b'strict', 0),
            (b'\x02\xde', b'strict', 0),
            (b'\x02\xde', b'replace', 0),
        ),
        code='''
            PyObject* wrap_PyUnicode_DecodeUTF16Stateful(const char* bytes, Py_ssize_t size, const char* errors, int byteorder) {
                Py_ssize_t consumed = 0;
                PyObject* res = PyUnicode_DecodeUTF16Stateful(bytes, size, errors, &byteorder, &consumed);
                if (!res)
                    return NULL;
                return Py_BuildValue("On", res, consumed);
            }
        ''',
        callfunction="wrap_PyUnicode_DecodeUTF16Stateful",
        resultspec="O",
        argspec='y#yi',
        arguments=["char* bytes", "Py_ssize_t size", "char* errors", "int byteorder"],
        cmpfunc=unhandled_error_compare
    )

    test_PyUnicode_DecodeLocaleAndSize = CPyExtFunction(
        lambda args: args[0].decode(locale.getencoding(), errors=args[1].decode('ascii')),
        lambda: (
            (b'hello', b'strict'),
        ),
        resultspec="O",
        argspec='y#y',
        arguments=["char* bytes", "Py_ssize_t size", "char* errors"],
        cmpfunc=unhandled_error_compare
    )

    test_PyUnicode_DecodeLocale = CPyExtFunction(
        lambda args: args[0].decode(locale.getencoding(), errors=args[1].decode('ascii')),
        lambda: (
            (b'hello', b'strict'),
        ),
        resultspec="O",
        argspec='yy',
        arguments=["char* bytes", "char* errors"],
        cmpfunc=unhandled_error_compare
    )

    test_PyUnicode_AsLatin1String = CPyExtFunction(
        lambda args: args[0].encode("iso-8859-1"),
        lambda: (
            ("hello",),
            ("hellö",),
            (UnicodeSubclass("asdf"),),
        ),
        resultspec="O",
        argspec='O',
        arguments=["PyObject* s"],
        cmpfunc=unhandled_error_compare
    )

    test_PyUnicode_AsASCIIString = CPyExtFunction(
        lambda args: args[0].encode("ascii"),
        lambda: (
            ("hello",),
            ("hellö",),
            (UnicodeSubclass("asdf"),),
        ),
        resultspec="O",
        argspec='O',
        arguments=["PyObject* s"],
        cmpfunc=unhandled_error_compare
    )

    test_PyUnicode_Format = CPyExtFunction(
        lambda args: args[0] % args[1],
        lambda: (
            ("%s, %s", ("hello", "world")),
            ("hellö, %s", ("wörld",)),
            ("%s, %r", ("hello", "world")),
            ("nothing else", tuple()),
            (UnicodeSubclass("%s, %r"), ("hello", "world")),
            ("%d.%d", (42, 123)),
        ),
        resultspec="O",
        argspec='OO',
        arguments=["PyObject* format", "PyObject* fmt_args"],
        cmpfunc=unhandled_error_compare
    )

    test_PyUnicode_Check = CPyExtFunction(
        lambda args: isinstance(args[0], str),
        lambda: (
            ("hello",),
            ("hellö",),
            (b"hello",),
            ("hellö",),
            (['a', 'b', 'c'],),
            (UnicodeSubclass("asdf"),),
        ),
        resultspec="i",
        argspec='O',
        arguments=["PyObject* o"],
        cmpfunc=unhandled_error_compare
    )

    test_PyUnicode_FindChar = CPyExtFunction(
        _reference_findchar,
        lambda: (
            ("hello", ord("l"), 0, 5, 1),
            ("hello", ord("l"), 0, 5, -1),
            ("hello", ord("x"), 0, 5, 1),
            ("hello", ord("l"), 0, 2, 1),
            ("hello", ord("l"), 3, 5, 1),
            ("hello", ord("l"), 4, 5, 1),
        ),
        code="""Py_ssize_t wrap_PyUnicode_FindChar(PyObject* str, Py_ssize_t ch, Py_ssize_t start, Py_ssize_t end, int direction) {
            return PyUnicode_FindChar(str, ch, start, end, direction);
        }
        """,
        resultspec="n",
        argspec='Onnni',
        arguments=["PyObject* str", "Py_ssize_t ch", "Py_ssize_t start", "Py_ssize_t end", "int direction"],
        callfunction="wrap_PyUnicode_FindChar",
        cmpfunc=unhandled_error_compare
    )

    test_PyUnicode_Substring = CPyExtFunction(
        lambda args: args[0][args[1]:args[2]],
        lambda: (
            ("hello", 0, 5),
            ("hello", 0, 0),
            ("hello", 0, 1),
            ("hello", 4, 5),
            ("hello", 1, 4),
            (UnicodeSubclass("asdf"), 2, 4),
        ),
        resultspec="O",
        argspec='Onn',
        arguments=["PyObject* str", "Py_ssize_t start", "Py_ssize_t end"],
        cmpfunc=unhandled_error_compare
    )

    test_PyUnicode_Join = CPyExtFunction(
        lambda args: args[0].join(args[1]),
        lambda: (
            (", ", [0, 1, 2, 3, 4, 5]),
            (", ", []),
            (", ", None),
            (", ", ("a", "b", "c")),
        ),
        resultspec="O",
        argspec='OO',
        arguments=["PyObject* str", "PyObject* seq"],
        cmpfunc=unhandled_error_compare
    )

    test_PyUnicode_Compare = CPyExtFunction(
        _reference_compare,
        lambda: (
            ("a", "a"),
            ("a", "b"),
            ("a", None),
            ("a", 1),
            (UnicodeSubclass("asdf"), "asdf"),
        ),
        resultspec="i",
        argspec='OO',
        arguments=["PyObject* left", "PyObject* right"],
        cmpfunc=unhandled_error_compare
    )

    test_PyUnicode_CompareWithASCIIString = CPyExtFunction(
        _reference_compare,
        lambda: (
            ("a", "a"),
            ("a", "b"),
            ("a", "ab"),
            ("ab", "a"),
            (UnicodeSubclass("asdf"), "asdf"),
        ),
        resultspec="i",
        argspec='Os',
        arguments=["PyObject* left", "const char* right"],
        cmpfunc=unhandled_error_compare
    )

    test_PyUnicode_EqualToUTF8 = CPyExtFunction(
        _reference_equal_to_utf8,
        lambda: (
            ("abc", b"abc"),
            ("abc", b"abd"),
            ("abc", b"abc\0def"),
            ("a\0bc", b"a\0bc"),
            ("你好世", "你好世".encode()),
            ("😀😁😂", "😀😁😂".encode()),
            ("\udcfe", "\udcfe".encode("utf-8", "surrogatepass")),
            (UnicodeSubclass("asdf"), b"asdf"),
        ),
        code="""int wrap_PyUnicode_EqualToUTF8(PyObject* left, const char* right, Py_ssize_t right_size) {
            return PyUnicode_EqualToUTF8(left, right);
        }
        """,
        resultspec="i",
        argspec='Oy#',
        arguments=["PyObject* left", "const char* right", "Py_ssize_t right_size"],
        callfunction="wrap_PyUnicode_EqualToUTF8",
        cmpfunc=unhandled_error_compare
    )

    test_PyUnicode_EqualToUTF8AndSize = CPyExtFunction(
        _reference_equal_to_utf8_and_size,
        lambda: (
            ("", b""),
            ("abc", b"abc"),
            ("abc", b"abd"),
            ("abc", b"abc\0def"),
            ("a\0bc", b"a\0bc"),
            ("¡¢£", "¡¢£".encode()),
            ("你好世", "你好世".encode()),
            ("😀😁😂", "😀😁😂".encode()),
            ("\U0010ffff", "\U0010ffff".encode()),
            ("\udcfe", "\udcfe".encode("utf-8", "surrogatepass")),
            (UnicodeSubclass("asdf"), b"asdf"),
        ),
        resultspec="i",
        argspec='Oy#',
        arguments=["PyObject* left", "const char* right", "Py_ssize_t right_size"],
        cmpfunc=unhandled_error_compare
    )

    test_PyUnicode_Tailmatch = CPyExtFunction(
        _reference_tailmatch,
        lambda: (
            ("abc", "a", 0, 1, 0),
            ("abc", "a", 0, 1, 1),
            ("abc", "a", 0, 0, 1),
            ("abc", "c", 0, 1, 0),
            ("abc", "c", 0, 1, 1),
            ("abc", None, 0, 1, 1),
            ("abc", 1, 1, 0, 1),
        ),
        resultspec="i",
        argspec='OOnni',
        arguments=["PyObject* left", "PyObject* right", "Py_ssize_t start", "Py_ssize_t end", "int direction"],
        cmpfunc=unhandled_error_compare
    )

    test_PyUnicode_FromOrdinal = CPyExtFunction(
        lambda args: chr(args[0]),
        lambda: (
            (97,),
            (65,),
            (332,),
        ),
        resultspec="O",
        argspec='i',
        arguments=["int ordinal"],
        cmpfunc=unhandled_error_compare
    )

    # NOTE: this test assumes that Python uses UTF-8 encoding for source files
    test_PyUnicode_FromKindAndData = CPyExtFunction(
        lambda args: args[3],
        lambda: (
            (4, bytearray([0xA2, 0x0E, 0x02, 0x00]), 1, "𠺢"),
            (4, bytearray([0xA2, 0x0E, 0x02, 0x00, 0x4C, 0x0F, 0x02, 0x00]), 2, "𠺢𠽌"),
            (2, bytearray([0x30, 0x20]), 1, "‰"),
            (2, bytearray([0x30, 0x20, 0x3C, 0x20]), 2, "‰‼"),
        ),
        code='''PyObject* wrap_PyUnicode_FromKindAndData(int kind, Py_buffer buffer, Py_ssize_t size, PyObject* dummy) {
            return PyUnicode_FromKindAndData(kind, (const char *)buffer.buf, size);
        }
        ''',
        resultspec="O",
        argspec='iy*nO',
        arguments=["int kind", "Py_buffer buffer", "Py_ssize_t size", "PyObject* dummy"],
        callfunction="wrap_PyUnicode_FromKindAndData",
        cmpfunc=unhandled_error_compare
    )

    test_PyUnicode_AsEncodedString = CPyExtFunction(
        _reference_as_encoded_string,
        lambda: (
            ("abcd", "ascii", "report"),
            ("abcd", "utf8", "report"),
            ("öüä", "ascii", "report"),
            ("öüä", "utf8", "report"),
            ("öüä", "ascii", "ignore"),
            ("öüä", "ascii", "replace"),
            (1, "ascii", "replace"),
            (UnicodeSubclass("asdf"), "ascii", "report"),
        ),
        resultspec="O",
        argspec='Oss',
        arguments=["PyObject* str", "const char* encoding", "const char* errors"],
        cmpfunc=unhandled_error_compare
    )

    test_PyUnicode_EncodeLocale = CPyExtFunction(
        # We don't want to make tests dependent on the current locale, so just test that ascii works
        lambda args: args[0].encode('ascii', args[1]),
        lambda: (
            ("hello", "strict"),
            (UnicodeSubclass("asdf"), "strict"),
        ),
        resultspec="O",
        argspec='Os',
        arguments=["PyObject* str", "const char* errors"],
        cmpfunc=unhandled_error_compare
    )

    test_PyUnicode_AsUnicodeEscapeString = CPyExtFunction(
        _reference_as_unicode_escape_string,
        lambda: (
            ("abcd",),
            ("öüä",),
            (1,),
            (UnicodeSubclass("asdf"),),
        ),
        resultspec="O",
        argspec='O',
        arguments=["PyObject* s"],
        cmpfunc=unhandled_error_compare
    )

    # NOTE: this test assumes that Python uses UTF-8 encoding for source files
    test_PyUnicode_FromWideChar = CPyExtFunction(
        lambda args: args[3],
        lambda: (
            (4, bytearray([0xA2, 0x0E, 0x02, 0x00]), 1, "𠺢"),
            (4, bytearray([0xA2, 0x0E, 0x02, 0x00, 0x4C, 0x0F, 0x02, 0x00]), 2, "𠺢𠽌"),
            (2, bytearray([0x30, 0x20]), 1, "‰"),
            (2, bytearray([0x30, 0x20, 0x3C, 0x20]), 2, "‰‼"),
        ),
        code='''PyObject* wrap_PyUnicode_FromWideChar(int expectedWcharSize, Py_buffer buffer, Py_ssize_t size, PyObject* dummy) {
            if (SIZEOF_WCHAR_T == expectedWcharSize) {
                return PyUnicode_FromWideChar((const wchar_t *) buffer.buf, size);
            }
            return dummy;
        }
        ''',
        resultspec="O",
        argspec='iy*nO',
        arguments=["int expectedWcharSize", "Py_buffer buffer", "Py_ssize_t size", "PyObject* dummy"],
        callfunction="wrap_PyUnicode_FromWideChar",
        cmpfunc=unhandled_error_compare
    )

    test_PyUnicode_New = CPyExtFunction(
        _reference_unicode_new,
        lambda: (
            (134818, bytearray([0xA2, 0x0E, 0x02, 0x00]), 1, "𠺢"),
            (134988, bytearray([0xA2, 0x0E, 0x02, 0x00, 0x4C, 0x0F, 0x02, 0x00]), 2, "𠺢𠽌"),
            (8240, bytearray([0x30, 0x20]), 1, "‰"),
            (8252, bytearray([0x30, 0x20, 0x3C, 0x20]), 2, "‰‼"),
            (127, bytearray([0x61, 0x62, 0x63, 0x64]), 4, "abcd"),
            (127, bytearray([0x61, 0x62, 0x63, 0x64]), 2, "ab"),
            (127, bytearray(), -1, SystemError),
            (0x10ffff, bytearray(), sys.maxsize, MemoryError),
            (0x110000, bytearray(), 1, SystemError),
        ),
        code='''PyObject* wrap_PyUnicode_New(Py_ssize_t maxchar, Py_buffer buffer, Py_ssize_t nchars, PyObject* dummy) {
            PyObject* obj = PyUnicode_New(nchars, (Py_UCS4) maxchar);
            if (obj == NULL) {
                return NULL;
            }
            void* data = PyUnicode_DATA(obj);
            size_t char_size;
            if (maxchar < 256) {
                char_size = 1;
            } else if (maxchar < 65536) {
                char_size = 2;
            } else {
                char_size = 4;
            }
            memcpy(data, buffer.buf, nchars * char_size);
            PyUnicode_READY(obj);
            return obj;
        }
        ''',
        resultspec="O",
        argspec='ny*nO',
        arguments=["Py_ssize_t maxchar", "Py_buffer buffer", "Py_ssize_t nchars", "PyObject* dummy"],
        callfunction="wrap_PyUnicode_New",
        cmpfunc=unhandled_error_compare
    )

    test__PyUnicodeWriter_Finish_overallocated = CPyExtFunction(
        lambda args: "abcdefghij",
        lambda: ((),),
        code='''PyObject* wrap__PyUnicodeWriter_Finish_overallocated() {
            _PyUnicodeWriter writer;
            _PyUnicodeWriter_Init(&writer);
            writer.overallocate = 1;
            if (_PyUnicodeWriter_WriteASCIIString(&writer, "abcdefghij", 10) < 0) {
                _PyUnicodeWriter_Dealloc(&writer);
                return NULL;
            }
            return _PyUnicodeWriter_Finish(&writer);
        }
        ''',
        resultspec="O",
        argspec='',
        arguments=[],
        callfunction="wrap__PyUnicodeWriter_Finish_overallocated",
    )

    test_PyUnicode_ReadChar = CPyExtFunction(
        _reference_readchar,
        lambda: (
            ("hello", 0),
            ("hello", 4),
            ("hello", 100),
            ("hello", -1),
            ("höllö", 4),
            (UnicodeSubclass("asdf"), 1),
        ),
        code='''PyObject* wrap_PyUnicode_ReadChar(PyObject* unicode, Py_ssize_t index) {
            Py_UCS4 res = PyUnicode_ReadChar(unicode, index);
            if (res == -1 && PyErr_Occurred()) {
               return NULL;
            }
            return PyLong_FromLong((long) res);
        }
        ''',
        resultspec="O",
        argspec='On',
        arguments=["PyObject* str", "Py_ssize_t index"],
        callfunction="wrap_PyUnicode_ReadChar",
        cmpfunc=unhandled_error_compare
    )

    test_PyUnicode_Contains = CPyExtFunction(
        _reference_contains,
        lambda: (
            ("aaa", "bbb"),
            ("aaa", "a"),
            (UnicodeSubclass("asdf"), "s"),
        ),
        resultspec="i",
        argspec='OO',
        arguments=["PyObject* haystack", "PyObject* needle"],
        cmpfunc=unhandled_error_compare
    )

    test_PyUnicode_Split = CPyExtFunction(
        lambda args: args[0].split(args[1], args[2]),
        lambda: (
            ("foo.bar.baz", ".", 0),
            ("foo.bar.baz", ".", 1),
            (UnicodeSubclass("foo.bar.baz"), ".", 1),
            ("foo.bar.baz", 7, 0),
        ),
        resultspec="O",
        argspec='OOn',
        arguments=["PyObject* string", "PyObject* sep", "Py_ssize_t maxsplit"],
        cmpfunc=unhandled_error_compare
    )

    test_PyUnicode_Find = CPyExtFunction(
        _reference_find,
        lambda: (
            ("<a> <a> <a>", "<a>", 0, -1, 1),
            ("<a> <a> <a>", "<a>", 0, -1, -1),
            ("<a> <a> <a>", "<a>", 2, -1, 1),
            ("<a> <a> <a>", "<a>", 2, 5, 1),
            ("<a> <a> <a>", "<a>", 2, 10, 1),
            ("<a> <a> <a>", "<a>", 2, 10, -1),
            ("<a> <a> <a>", "<>", 0, -1, 1),
        ),
        code="""
        PyObject* wrap_PyUnicode_Find(PyObject* string, PyObject* sub, Py_ssize_t start, Py_ssize_t end, int direction) {
            Py_ssize_t result = PyUnicode_Find(string, sub, start, end, direction);
            if (result == -2)
                return NULL;
            return PyLong_FromLong(result);
        }
        """,
        callfunction='wrap_PyUnicode_Find',
        resultspec="O",
        argspec='OOnni',
        arguments=["PyObject* string", "PyObject* sub", "Py_ssize_t start", "Py_ssize_t end", "int direction"],
        cmpfunc=unhandled_error_compare
    )

    test_PyUnicode_Count = CPyExtFunction(
        lambda args: args[0].count(args[1], args[2], args[3]),
        lambda: (
            (". .. ....", ".", 0, -1),
            (". .. ....", ".", 3, 7),
            (". .. ....", ".", 3, 19),
            (". .. ....", "..", 0, -1),
            (". .. ....", "...", 0, 4),
        ),
        resultspec="n",
        argspec='OOnn',
        arguments=["PyObject* string", "PyObject* sub", "Py_ssize_t start", "Py_ssize_t end"],
        cmpfunc=unhandled_error_compare
    )

    test_PyUnicode_DATA = CPyExtFunction(
        _reference_data,
        lambda: (
            ("asdf",),
            ("ššš",),
            ("すごい",),
            ("😂",),
            (UnicodeSubclass("asdf"),)
        ),
        code='''
        PyObject* wrap_PyUnicode_DATA(PyObject* string) {
            const char* data = (const char*)PyUnicode_DATA(string);
            Py_ssize_t size = PyUnicode_GET_LENGTH(string) * (Py_ssize_t)PyUnicode_KIND(string);
            return PyBytes_FromStringAndSize(data, size);
        }
        ''',
        callfunction='wrap_PyUnicode_DATA',
        resultspec='O',
        argspec='O',
        arguments=["PyObject* string"],
        cmpfunc=unhandled_error_compare,
    )

    test_PyUnicodeDecodeError_Create = CPyExtFunction(
        lambda args: UnicodeDecodeError(*args),
        lambda: (
            ("utf-8", b"asdf", 1, 2, "some reason"),
        ),
        resultspec="O",
        argspec="sy#nns",
        arguments=["const char* encoding", "const char* object", "Py_ssize_t length", "Py_ssize_t start", "Py_ssize_t end", "const char* reason"]
    )

    test_PyUnicode_FSDecoder = CPyExtFunction(
        lambda args: os.fsdecode(args[0]),
        lambda: (
            (os.path.realpath(os_helper.TESTFN),),
            (b"name-\xff",),
        ),
        code='''PyObject* wrap_PyUnicode_FSDecoder(PyObject* path) {
            PyObject* res;
            int ret = PyUnicode_FSDecoder(path, &res);
            if (ret <= 0 && PyErr_Occurred()) {
               return NULL;
            }
            return res;
        }
        ''',
        resultspec="O",
        argspec='O',
        arguments=["PyObject* path"],
        callfunction="wrap_PyUnicode_FSDecoder",
        cmpfunc=unhandled_error_compare
    )

    test_PyUnicode_DecodeFSDefault = CPyExtFunction(
        lambda args: os.fsdecode(args[0]),
        lambda: (
            (b"name",),
            (b"name-\xff",),
        ),
        code='''PyObject* wrap_PyUnicode_DecodeFSDefault(PyObject* path) {
            char* data;
            Py_ssize_t size;
            if (PyBytes_AsStringAndSize(path, &data, &size) < 0) {
                return NULL;
            }
            return PyUnicode_DecodeFSDefault(data);
        }
        ''',
        resultspec="O",
        argspec='O',
        arguments=["PyObject* path"],
        callfunction="wrap_PyUnicode_DecodeFSDefault",
        cmpfunc=unhandled_error_compare
    )

    test_PyUnicode_DecodeFSDefaultAndSize = CPyExtFunction(
        lambda args: os.fsdecode(args[0][:args[1]]),
        lambda: (
            (b"name", 4),
            (b"name-\xff", 6),
            (b"name-\xff-suffix", 6),
        ),
        code='''PyObject* wrap_PyUnicode_DecodeFSDefaultAndSize(PyObject* path, Py_ssize_t size) {
            char* data;
            Py_ssize_t path_size;
            if (PyBytes_AsStringAndSize(path, &data, &path_size) < 0) {
                return NULL;
            }
            return PyUnicode_DecodeFSDefaultAndSize(data, size);
        }
        ''',
        resultspec="O",
        argspec='On',
        arguments=["PyObject* path", "Py_ssize_t size"],
        callfunction="wrap_PyUnicode_DecodeFSDefaultAndSize",
        cmpfunc=unhandled_error_compare
    )


class TestUnicodeObject(unittest.TestCase):
    def test_unicode_new_materialized_string_survives_collection(self):
        TestUnicodeNewLifetime = CPyExtType(
            "TestUnicodeNewLifetime",
            r'''
            static PyObject *held_unicode = NULL;

            static PyObject* create_unicode(PyObject* self, PyObject* args) {
                Py_ssize_t length;
                unsigned int character;
                int hold = 0;
                PyObject *callback = Py_None;
                if (!PyArg_ParseTuple(args, "nI|pO", &length, &character, &hold, &callback)) {
                    return NULL;
                }
                PyObject *result = PyUnicode_New(length, character);
                if (result == NULL) {
                    return NULL;
                }
                int kind = PyUnicode_KIND(result);
                void *data = PyUnicode_DATA(result);
                for (Py_ssize_t i = 0; i < length; i++) {
                    PyUnicode_WRITE(kind, data, i, character);
                }
                if (hold) {
                    Py_XSETREF(held_unicode, Py_NewRef(result));
                }
                if (callback != Py_None) {
                    PyObject *callback_result = PyObject_CallOneArg(callback, result);
                    if (callback_result == NULL) {
                        Py_DECREF(result);
                        return NULL;
                    }
                    Py_DECREF(callback_result);
                }
                return result;
            }

            static PyObject* release_unicode(PyObject* self, PyObject* unused) {
                Py_CLEAR(held_unicode);
                Py_RETURN_NONE;
            }
            ''',
            tp_methods='''
            {"create_unicode", (PyCFunction)create_unicode, METH_VARARGS | METH_STATIC, ""},
            {"release_unicode", (PyCFunction)release_unicode, METH_NOARGS | METH_STATIC, ""}
            ''',
        )

        for character in (0x61, 0xe9, 0x20ac, 0x1f600):
            for length in (37, 256 * 1024):
                for hold in (False, True):
                    for before_return in (False, True):
                        with self.subTest(character=character, length=length, hold=hold, before_return=before_return):
                            shared = []

                            def materialize(value):
                                shared.append(str(value))

                            try:
                                # A callback can share the native view before RETURN_TO_MANAGED.
                                original = TestUnicodeNewLifetime.create_unicode(
                                    length, character, hold, materialize if before_return else None)
                                if not before_return:
                                    materialize(original)
                            finally:
                                TestUnicodeNewLifetime.release_unicode()
                            del original
                            for _ in range(3):
                                gc.collect()
                            # Only the shared TruffleString should keep its backing storage alive.
                            replacements = [TestUnicodeNewLifetime.create_unicode(length, character + 1) for _ in range(4)]
                            assert shared[0] == chr(character) * length
                            assert all(value == chr(character + 1) * length for value in replacements)

    def test_fromordinal_latin1_cache(self):
        TestOrdinalCache = CPyExtType(
            "TestOrdinalCache",
            r'''
            static PyObject* ordinal_value(PyObject* self, PyObject* ordinal_obj) {
                long ordinal = PyLong_AsLong(ordinal_obj);
                if (ordinal == -1 && PyErr_Occurred()) {
                    return NULL;
                }
                return PyUnicode_FromOrdinal((int)ordinal);
            }

            static PyObject* ordinal_pointer(PyObject* self, PyObject* ordinal_obj) {
                PyObject* value = ordinal_value(self, ordinal_obj);
                if (value == NULL) {
                    return NULL;
                }
                PyObject* result = PyLong_FromVoidPtr(value);
                Py_DECREF(value);
                return result;
            }

            static PyObject* interned_a_pointer(PyObject* self, PyObject* unused) {
                PyObject* value = PyUnicode_InternFromString("A");
                if (value == NULL) {
                    return NULL;
                }
                PyObject* result = PyLong_FromVoidPtr(value);
                Py_DECREF(value);
                return result;
            }
            ''',
            tp_methods='''
            {"ordinal_value", (PyCFunction)ordinal_value, METH_O, ""},
            {"ordinal_pointer", (PyCFunction)ordinal_pointer, METH_O, ""},
            {"interned_a_pointer", (PyCFunction)interned_a_pointer, METH_NOARGS, ""}
            ''',
        )
        tester = TestOrdinalCache()
        pointers = [tester.ordinal_pointer(i) for i in range(256)]
        assert len(set(pointers)) == 256
        assert tester.interned_a_pointer() == pointers[ord("A")]
        for i, pointer in enumerate(pointers):
            assert tester.ordinal_value(i) == chr(i)
            assert tester.ordinal_pointer(i) == pointer
            for _ in range(10):
                assert tester.ordinal_pointer(i) == pointer
        if GRAALPYTHON:
            TestOrdinalMetadata = CPyExtType(
                "TestOrdinalMetadata",
                r'''
                static PyObject* ordinal_metadata(PyObject* self, PyObject* ordinal_obj) {
                    long ordinal = PyLong_AsLong(ordinal_obj);
                    if (ordinal == -1 && PyErr_Occurred()) {
                        return NULL;
                    }
                    PyObject* value = PyUnicode_FromOrdinal((int)ordinal);
                    if (value == NULL) {
                        return NULL;
                    }
                    (void)PyUnicode_DATA(value);
                    Py_hash_t hash = PyObject_Hash(value);
                    if (hash == -1) {
                        Py_DECREF(value);
                        return NULL;
                    }
                    PyObject* result = Py_BuildValue("(nnn)",
                                                     (Py_ssize_t)Py_REFCNT(value),
                                                     (Py_ssize_t)PyUnicode_CHECK_INTERNED(value),
                                                     (Py_ssize_t)hash);
                    Py_DECREF(value);
                    return result;
                }
                ''',
                tp_methods='''
                {"ordinal_metadata", (PyCFunction)ordinal_metadata, METH_O, ""}
                ''',
            )
            metadata_tester = TestOrdinalMetadata()
            for i in range(256):
                refcnt, interned, object_hash = metadata_tester.ordinal_metadata(i)
                assert refcnt == 0xFFFFFFFF
                assert interned != 0
                assert object_hash == hash(chr(i))

        non_latin1_pointer = tester.ordinal_pointer(256)
        assert non_latin1_pointer not in pointers
        with self.assertRaises(ValueError):
            tester.ordinal_value(-1)
        with self.assertRaises(ValueError):
            tester.ordinal_value(0x110000)

        import threading
        worker_pointer = []

        def get_worker_pointer():
            worker_pointer.append(tester.ordinal_pointer(42))

        worker = threading.Thread(target=get_worker_pointer)
        worker.start()
        worker.join()
        assert worker_pointer == [pointers[42]]

    def test_intern(self):
        TestIntern = CPyExtType(
            "TestIntern",
            '''
            static PyObject* set_intern_str(PyObject* self, PyObject* str) {
                Py_INCREF(str);
                PyUnicode_InternInPlace(&str);
                ((TestInternObject*)self)->str = str;
                return str;
            }

            static PyObject* check_is_same_str_ptr(PyObject* self, PyObject* str) {
                Py_INCREF(str);
                PyUnicode_InternInPlace(&str);
                if (str == ((TestInternObject*)self)->str) {
                    Py_RETURN_TRUE;
                } else {
                    Py_RETURN_FALSE;
                }
            }
            ''',
            cmembers="PyObject *str;",
            tp_methods='''
            {"set_intern_str", (PyCFunction)set_intern_str, METH_O, ""},
            {"check_is_same_str_ptr", (PyCFunction)check_is_same_str_ptr, METH_O, ""}
            ''',
        )
        tester = TestIntern()
        s1 = b'some text'.decode('ascii')
        s2 = b'some text'.decode('ascii')
        assert tester.set_intern_str(s1) == s2
        assert tester.check_is_same_str_ptr(s2)


    def test_intern_state_preserved_during_lazy_initialization(self):
        TestLazyIntern = CPyExtType(
            "TestLazyIntern",
            '''
            static PyObject* check_intern_state_after_data(PyObject* Py_UNUSED(self), PyObject* str) {
                Py_INCREF(str);
                PyUnicode_InternInPlace(&str);
                if (str == NULL) {
                    return NULL;
                }

                unsigned int before = PyUnicode_CHECK_INTERNED(str);
                void *data = PyUnicode_DATA(str);
                unsigned int after = PyUnicode_CHECK_INTERNED(str);
                int preserved = data != NULL && before != SSTATE_NOT_INTERNED && after == before;
                Py_DECREF(str);
                return PyBool_FromLong(preserved);
            }
            ''',
            tp_methods='''
            {"check_intern_state_after_data", (PyCFunction)check_intern_state_after_data, METH_O, ""}
            ''',
        )
        tester = TestLazyIntern()
        string = b'lazy intern state'.decode('ascii')
        assert tester.check_intern_state_after_data(string)


    def test_unicode_data(self):
        TestUnicodeData = CPyExtType(
            "TestUnicodeData",
            '''
            #define NCHARS ((Py_ssize_t) 5)
            static PyObject* create_compact(void) {
                PyObject* obj = PyUnicode_New(NCHARS, (Py_UCS4) 128);
                if (obj == NULL) {
                    return NULL;
                }
                void* data = PyUnicode_DATA(obj);
                memcpy(data, "hello", NCHARS);
                PyUnicode_READY(obj);
                return obj;
            }

            static PyObject* compact_unicode_as_bytes(PyObject *Py_UNUSED(self), PyObject *Py_UNUSED(arg)) {
                // PyUnicode_New always returns a compact string (on GraalPy and CPython)
                PyObject *compact = create_compact();
                if (!PyUnicode_IS_COMPACT(compact)) {
                    PyErr_SetString(PyExc_TypeError, "expected compact unicode object");
                    return NULL;
                }
                void *data = PyUnicode_DATA(compact);
                Py_ssize_t n = PyUnicode_GET_LENGTH(compact);
                return PyBytes_FromStringAndSize(data, n);
            }

            static PyObject* noncompact_unicode_as_bytes(PyObject *Py_UNUSED(self), PyObject *arg) {
                if (PyUnicode_IS_COMPACT(arg)) {
                    PyErr_SetString(PyExc_TypeError, "expected non-compact unicode object");
                    return NULL;
                }
                void *data = PyUnicode_DATA(arg);
                Py_ssize_t n = PyUnicode_GET_LENGTH(arg);
                return PyBytes_FromStringAndSize(data, n);
            }

            static PyObject* compact_unicode_as_utf8(PyObject *Py_UNUSED(self), PyObject *Py_UNUSED(arg)) {
                PyObject *compact = create_compact();
                if (compact == NULL) {
                    return NULL;
                }
                if (!PyUnicode_IS_COMPACT(compact) || PyUnicode_IS_ASCII(compact)) {
                    Py_DECREF(compact);
                    PyErr_SetString(PyExc_TypeError, "expected compact non-ASCII layout");
                    return NULL;
                }

                Py_ssize_t size1;
                const char *utf8_1 = PyUnicode_AsUTF8AndSize(compact, &size1);
                if (utf8_1 == NULL) {
                    Py_DECREF(compact);
                    return NULL;
                }
                Py_ssize_t size2;
                const char *utf8_2 = PyUnicode_AsUTF8AndSize(compact, &size2);
                if (utf8_2 == NULL) {
                    Py_DECREF(compact);
                    return NULL;
                }
                if (utf8_1 != utf8_2 || size1 != size2) {
                    Py_DECREF(compact);
                    PyErr_SetString(PyExc_RuntimeError, "UTF-8 cache was not reused");
                    return NULL;
                }
                if (!PyUnicode_IS_COMPACT(compact) || PyUnicode_IS_ASCII(compact)) {
                    Py_DECREF(compact);
                    PyErr_SetString(PyExc_RuntimeError, "UTF-8 conversion changed the Unicode layout");
                    return NULL;
                }

                PyObject *result = PyBytes_FromStringAndSize(utf8_1, size1);
                Py_DECREF(compact);
                return result;
            }
            ''',
            tp_methods='''
            {"compact_unicode_as_bytes", (PyCFunction)compact_unicode_as_bytes, METH_NOARGS, ""},
            {"noncompact_unicode_as_bytes", (PyCFunction)noncompact_unicode_as_bytes, METH_O, ""},
            {"compact_unicode_as_utf8", (PyCFunction)compact_unicode_as_utf8, METH_NOARGS, ""}
            ''',
        )
        tester = TestUnicodeData()

        # on CPython: unicode subclasses are always non-compact
        # on GraalPy: managed unicode objects are always non-compact
        noncompact_unicode = CustomString("hello")

        assert tester.compact_unicode_as_bytes() == b'hello'
        assert tester.noncompact_unicode_as_bytes(noncompact_unicode) == b'hello'
        assert tester.compact_unicode_as_utf8() == b'hello'

    def test_native_buffer_retention(self):
        if not (GRAALPYTHON and __graalpython__.is_native):
            return

        TestNativeBuffers = CPyExtType(
            "TestNativeBuffers",
            r'''
            static PyObject* inspect_unicode_buffers(PyObject *Py_UNUSED(self), PyObject *args) {
                PyObject *obj;
                int mode;
                if (!PyArg_ParseTuple(args, "Oi", &obj, &mode)) {
                    return NULL;
                }
                if (!PyUnicode_Check(obj) || mode < 0 || mode > 3) {
                    PyErr_SetString(PyExc_TypeError, "expected a Unicode object and a valid mode");
                    return NULL;
                }

                void *data = NULL;
                void *data_again = NULL;
                const char *utf8 = NULL;
                const char *utf8_again = NULL;
                Py_ssize_t utf8_size = 0;

                if (mode == 0 || mode == 2) {
                    data = PyUnicode_DATA(obj);
                    data_again = PyUnicode_DATA(obj);
                }
                if (mode == 1 || mode == 3 || mode == 2) {
                    utf8 = PyUnicode_AsUTF8AndSize(obj, &utf8_size);
                    if (utf8 == NULL) {
                        return NULL;
                    }
                    Py_ssize_t ignored_size;
                    utf8_again = PyUnicode_AsUTF8AndSize(obj, &ignored_size);
                    if (utf8_again == NULL) {
                        return NULL;
                    }
                    if (ignored_size != utf8_size) {
                        PyErr_SetString(PyExc_RuntimeError, "UTF-8 size was not reused");
                        return NULL;
                    }
                }
                if (mode == 3) {
                    data = PyUnicode_DATA(obj);
                    data_again = PyUnicode_DATA(obj);
                }

                Py_ssize_t data_size = data == NULL ? 0 : PyUnicode_GET_LENGTH(obj) * PyUnicode_KIND(obj);
                PyObject *data_contents = data == NULL ? Py_NewRef(Py_None) : PyBytes_FromStringAndSize(data, data_size);
                PyObject *utf8_contents = utf8 == NULL ? Py_NewRef(Py_None) : PyBytes_FromStringAndSize(utf8, utf8_size);
                if (data_contents == NULL || utf8_contents == NULL) {
                    Py_XDECREF(data_contents);
                    Py_XDECREF(utf8_contents);
                    return NULL;
                }

                PyObject *result = PyTuple_New(6);
                if (result == NULL) {
                    Py_DECREF(data_contents);
                    Py_DECREF(utf8_contents);
                    return NULL;
                }
                PyTuple_SET_ITEM(result, 0, PyLong_FromVoidPtr(data));
                PyTuple_SET_ITEM(result, 1, PyLong_FromVoidPtr((void *) utf8));
                PyTuple_SET_ITEM(result, 2, PyLong_FromVoidPtr(data_again));
                PyTuple_SET_ITEM(result, 3, PyLong_FromVoidPtr((void *) utf8_again));
                PyTuple_SET_ITEM(result, 4, data_contents);
                PyTuple_SET_ITEM(result, 5, utf8_contents);
                return result;
            }

            static PyObject *held_unicode;

            static PyObject* create_unicode(PyObject *Py_UNUSED(self), PyObject *Py_UNUSED(arg)) {
                return PyUnicode_FromString("buffer retention: \xc4\x8d");
            }

            static PyObject* hold_unicode(PyObject *Py_UNUSED(self), PyObject *obj) {
                if (!PyUnicode_Check(obj)) {
                    PyErr_SetString(PyExc_TypeError, "expected a Unicode object");
                    return NULL;
                }
                Py_XDECREF(held_unicode);
                Py_INCREF(obj);
                held_unicode = obj;
                Py_RETURN_NONE;
            }

            static PyObject* release_unicode(PyObject *Py_UNUSED(self), PyObject *Py_UNUSED(arg)) {
                Py_CLEAR(held_unicode);
                Py_RETURN_NONE;
            }
            ''',
            tp_methods='''
            {"inspect_unicode_buffers", (PyCFunction)inspect_unicode_buffers, METH_VARARGS, ""},
            {"create_unicode", (PyCFunction)create_unicode, METH_NOARGS, ""},
            {"hold_unicode", (PyCFunction)hold_unicode, METH_O, ""},
            {"release_unicode", (PyCFunction)release_unicode, METH_NOARGS, ""}
            ''',
        )
        tester = TestNativeBuffers()

        for mode in range(4):
            string = tester.create_unicode()
            tester.hold_unicode(string)
            before = tester.inspect_unicode_buffers(string, mode)
            for _ in range(3):
                gc.collect()
            after = tester.inspect_unicode_buffers(string, mode)
            tester.release_unicode()
            assert before == after, (mode, before, after)

            data_ptr, utf8_ptr, data_again, utf8_again, data_contents, utf8_contents = before
            if mode in (0, 2, 3):
                assert data_ptr != 0
                assert data_ptr == data_again
                assert data_contents is not None
            else:
                assert data_ptr == 0
                assert data_contents is None
            if mode in (1, 2, 3):
                assert utf8_ptr != 0
                assert utf8_ptr == utf8_again
                assert utf8_contents is not None
            else:
                assert utf8_ptr == 0
                assert utf8_contents is None


class TestNativeUnicodeSubclass(unittest.TestCase):
    def test_builtins(self):
        s = UnicodeSubclass("asdf")
        assert is_native_object(s)
        assert type(s) is UnicodeSubclass
        assert len(s) == 4
        assert s[1] == 's'
        assert s == "asdf"
        assert s + "gh" == "asdfgh"
        assert s > "asc"
        assert s >= "asdf"
        assert s < "b"
        assert s <= "asdf"
        assert s[1:] == "sdf"
        assert "sd" in s
        assert UnicodeSubclass("<{}>").format("asdf") == "<asdf>"
        assert UnicodeSubclass("<%s>") % "asdf" == "<asdf>"

    def test_module_dict_key(self):
        from types import ModuleType

        module = ModuleType("test")
        module.value = 1
        d = vars(module)
        key = UnicodeSubclass("value")
        items = iter(d.items())
        assert d[key] == 1
        assert d.pop(UnicodeSubclass("missing"), None) is None
        d[key] = 2
        assert dict(items)["value"] == 2
        assert d.pop(key) == 2
        assert "value" not in d
