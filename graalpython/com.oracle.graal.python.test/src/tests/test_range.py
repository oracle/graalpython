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

import operator
import pickle
import sys


def test_eq():
    # same start, just one element (the start) => step does not matter
    assert range(10, 20, 10) == range(10, 30, 20)

    # empty ranges are always equal
    assert range(10, 20, -30) == range(20, 30, -40)

    assert range(True) == range(1)

def test_count():
    assert range(10).count(2) == 1
    assert range(3).count(-1) == 0
    assert range(3).count(0) == 1
    assert range(3).count(1) == 1
    assert range(3).count(2) == 1
    assert range(3).count(3) == 0
    assert type(range(3).count(-1)) == int
    assert type(range(3).count(1)) == int
    # assert range(10**20).count(1) == 1
    # assert range(10**20).count(10**20)
    # assert range(1, 2**100, 2).count(2**87)
    # assert range(1, 2**100, 2).count(2**87+1)
    assert range(10).count(2**80 // 2**79) == 1


def test_long_range_iteration():
    boundary = 1 << 63
    base = 1 << 32
    cases = (
        (range(base, base + 6, 2), [base, base + 2, base + 4]),
        (range(boundary - 5, boundary - 1, 3), [boundary - 5, boundary - 2]),
        (range(-boundary + 4, -boundary, -3), [-boundary + 4, -boundary + 1]),
        (range(-boundary, boundary - 1, boundary - 1), [-boundary, -1, boundary - 2]),
        (range(0, -boundary, -boundary), [0]),
        (range(base, base, -1), []),
    )
    for values, expected in cases:
        assert [value for value in values] == expected
        assert list(values) == expected
        assert list(pickle.loads(pickle.dumps(iter(values)))) == expected
        assert [value for value in reversed(values)] == expected[::-1]


def test_long_range_iterator_state():
    def restore_state(iterator, index):
        iterator.__setstate__(index)

    small_iterator = iter(range(3))
    restore_state(small_iterator, 1)
    assert next(small_iterator) == 1

    base = 1 << 32
    iterator = iter(range(base + 3))
    restore_state(iterator, base)
    assert operator.length_hint(iterator) == 3
    assert next(iterator) == base
    assert list(pickle.loads(pickle.dumps(iterator))) == [base + 1, base + 2]
    assert [value for value in iterator] == [base + 1, base + 2]
    assert operator.length_hint(iterator) == 0
    assert next(iterator, None) is None

    reverse_iterator = reversed(range(base, base + 3))
    reverse_iterator.__setstate__(1)
    assert operator.length_hint(reverse_iterator) == 2
    assert list(pickle.loads(pickle.dumps(reverse_iterator))) == [base + 1, base]

    boundary = 1 << 63
    wide_step_iterator = iter(range(-boundary, boundary - 1, boundary - 1))
    wide_step_iterator.__setstate__(2)
    assert next(wide_step_iterator) == boundary - 2
    assert next(wide_step_iterator, None) is None


def test_wide_range_iterator_reduce():
    for base in (1 << 32, 1 << 64):
        source = range(base, base + 3)
        iterator = iter(source)
        _, (reduced_range,), _ = iterator.__reduce__()
        assert reduced_range == source
        assert reduced_range is not source
        assert next(iterator) == base
        assert list(pickle.loads(pickle.dumps(iterator))) == [base + 1, base + 2]


def test_long_range_iterator_advances_state():
    base = 1 << 32
    for values in (range(base, base + 12, 2), range(base + 10, base - 2, -2)):
        iterator = iter(values)
        assert next(iterator) == values[0]
        iterator.__setstate__(2)
        assert operator.length_hint(iterator) == 3
        _, (remaining,), state = iterator.__reduce__()
        assert remaining == values[3:]
        assert state is None
        assert list(pickle.loads(pickle.dumps(iterator))) == list(values[3:])

        iterator.__setstate__(100)
        assert operator.length_hint(iterator) == 0
        assert next(iterator, None) is None

    class LegacyRangeIterator:
        def __reduce__(self):
            return iter, (range(base, base + 3),), 1

    assert list(pickle.loads(pickle.dumps(LegacyRangeIterator()))) == [base + 1, base + 2]
