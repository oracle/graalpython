# Copyright (c) 2025, Oracle and/or its affiliates. All rights reserved.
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

"""Regression tests for issue #1364: str subclass attribute names must be hashed."""


class RaisingHash(str):
    def __hash__(self):
        raise KeyError("hash")


class C:
    pass


def test_getattr_instance_uses_str_subclass_hash():
    try:
        getattr(C(), RaisingHash("x"), None)
    except KeyError as e:
        assert str(e) == "'hash'"
    else:
        assert False, "expected KeyError from __hash__"


def test_hasattr_instance_uses_str_subclass_hash():
    try:
        hasattr(C(), RaisingHash("x"))
    except KeyError as e:
        assert str(e) == "'hash'"
    else:
        assert False, "expected KeyError from __hash__"


def test_setattr_instance_uses_str_subclass_hash():
    try:
        setattr(C(), RaisingHash("x"), 1)
    except AttributeError as e:
        assert e.args[0] == "'C' object has no attribute 'x'"
    else:
        assert False, "expected AttributeError"


def test_getattr_without_dict_swallows_type_hash_failure():
    assert getattr(1, RaisingHash("real"), None) is None