# Copyright (c) 2026, Oracle and/or its affiliates. All rights reserved.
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

import pickle


def test_container_iterator_type_names():
    str_iter = type(iter("a"))
    assert str_iter.__name__ in ("str_ascii_iterator", "str_iterator")
    assert type(iter("α")).__name__ == "str_iterator"

    assert type(iter(b"a")).__name__ == "bytes_iterator"
    assert type(iter(bytearray(b"a"))).__name__ == "bytearray_iterator"
    assert type(iter([])).__name__ == "list_iterator"
    assert type(iter(())).__name__ == "tuple_iterator"
    assert type(iter(range(1))).__name__ == "range_iterator"
    assert type(iter(range(1 << 1000))).__name__ == "longrange_iterator"
    assert type(iter(set())).__name__ == "set_iterator"
    assert type(iter(frozenset())).__name__ == "set_iterator"
    assert type(reversed([])).__name__ == "list_reverseiterator"
    assert type(reversed([1, 2])).__name__ == "list_reverseiterator"


def test_container_iterator_types_are_not_shared():
    assert type(iter([])) is not type(iter(()))
    assert type(iter([])) is not type(iter(b"a"))
    assert type(iter(b"a")) is not type(iter(bytearray(b"a")))
    assert type(reversed([])) is not reversed
    assert type(reversed([])) is not type(iter([]))


def test_container_iterator_pickle_roundtrip():
    for obj in (
        [1, 2, 3],
        (1, 2, 3),
        b"abc",
        bytearray(b"abc"),
        "hello",
        range(5),
        set([1, 2, 3]),
    ):
        it = iter(obj)
        pos = 0
        for _ in range(2):
            next(it)
            pos += 1
        restored = pickle.loads(pickle.dumps(it))
        assert list(restored) == list(obj)[pos:]


def test_list_reverse_iterator_pickle():
    it = reversed([1, 2, 3, 4])
    next(it)
    restored = pickle.loads(pickle.dumps(it))
    assert list(restored) == [3, 2, 1]


def test_iterator_length_hint_and_setstate():
    it = iter([1, 2, 3, 4, 5])
    assert it.__length_hint__() == 5
    next(it)
    next(it)
    assert it.__length_hint__() == 3
    it.__setstate__(4)
    assert list(it) == [5]