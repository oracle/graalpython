# Copyright (c) 2019, 2026, Oracle and/or its affiliates.
# Copyright (C) 1996-2017 Python Software Foundation
#
# Licensed under the PYTHON SOFTWARE FOUNDATION LICENSE VERSION 2

import itertools, unittest, sys
from itertools import *


class PoolLengthHintTests(unittest.TestCase):
    class NegativeHint:
        def __getitem__(self, i):
            raise KeyError(i)

        def __length_hint__(self):
            return -1

    class BytesHint:
        def __getitem__(self, i):
            raise KeyError(i)

        def __length_hint__(self):
            return b';'

    class FailingLen:
        def __getitem__(self, i):
            raise KeyError(i)

        def __len__(self):
            raise ZeroDivisionError

    def test_combinations(self):
        self.assertRaises(ValueError, combinations, self.NegativeHint(), 1)
        self.assertRaises(TypeError, combinations, self.BytesHint(), 1)
        self.assertRaises(ZeroDivisionError, combinations, self.FailingLen(), 1)

    def test_combinations_with_replacement(self):
        self.assertRaises(ValueError, combinations_with_replacement, self.NegativeHint(), 1)
        self.assertRaises(TypeError, combinations_with_replacement, self.BytesHint(), 1)
        self.assertRaises(ZeroDivisionError, combinations_with_replacement, self.FailingLen(), 1)

    def test_permutations(self):
        self.assertRaises(ValueError, permutations, self.NegativeHint())
        self.assertRaises(TypeError, permutations, self.BytesHint())
        self.assertRaises(ZeroDivisionError, permutations, self.FailingLen())

    def test_product(self):
        self.assertRaises(ValueError, product, self.NegativeHint())
        self.assertRaises(TypeError, product, self.BytesHint())
        self.assertRaises(ZeroDivisionError, product, self.FailingLen())

    def test_sequence_subclass_pool(self):
        class Tup(tuple):
            def __len__(self):
                return -1

        class Byt(bytes):
            def __len__(self):
                raise ZeroDivisionError

        class Lst(list):
            def __iter__(self):
                raise KeyError('iter')

        class Str(str):
            def __iter__(self):
                return iter('xy')

        self.assertRaises(ValueError, combinations, Tup((1, 2)), 1)
        self.assertRaises(ZeroDivisionError, permutations, Byt(b'ab'))
        self.assertRaises(KeyError, combinations_with_replacement, Lst([1, 2]), 1)
        self.assertRaises(KeyError, product, Lst([1, 2]))
        self.assertEqual(list(combinations(Str('ab'), 1)), [('x',), ('y',)])
        self.assertEqual(list(combinations((1, 2), 1)), [(1,), (2,)])
        self.assertEqual(list(product([1, 2], b'a', 'b')), [(1, 97, 'b'), (2, 97, 'b')])

    def test_generator_pool(self):
        self.assertEqual(list(combinations((i for i in range(3)), 2)), [(0, 1), (0, 2), (1, 2)])
        self.assertEqual(list(permutations(iter([1, 2]))), [(1, 2), (2, 1)])


class CombinationsTests(unittest.TestCase):

    def test_combinations_with_replacement(self):
        cwr = combinations_with_replacement
        self.assertRaises(TypeError, cwr, 'abc')       # missing r argument
        self.assertRaises(TypeError, cwr, 'abc', 2, 1) # too many arguments
        self.assertRaises(TypeError, cwr, None)        # pool is not iterable
        self.assertRaises(ValueError, cwr, 'abc', -2)  # r is negative

        result = list()
        for a in cwr('ABC', 2):
            result += a
        correct = [('A','A'), ('A','B'), ('A','C'), ('B','B'), ('B','C'), ('C','C')]
        compare = list();
        for a in correct:
            compare += a;
        self.assertEqual(result,compare)


    def test_groupby(self):
        # Check whether it accepts arguments correctly
        self.assertEqual([], list(groupby([])))
        self.assertEqual([], list(groupby([], key=id)))
        self.assertRaises(TypeError, list, groupby('abc', []))
        self.assertRaises(TypeError, groupby, None)
        self.assertRaises(TypeError, groupby, 'abc', lambda x:x, 10)

        # Check normal input
        s = [(0, 10, 20), (0, 11,21), (0,12,21), (1,13,21), (1,14,22),
             (2,15,22), (3,16,23), (3,17,23)]
        dup = []
        for k, g in groupby(s, lambda r:r[0]):
            for elem in g:
                self.assertEqual(k, elem[0])
                dup.append(elem)
        self.assertEqual(s, dup)

        # Exercise pipes and filters style
        s = 'abracadabra'
        # sort s | uniq
        r = [k for k, g in groupby(sorted(s))]
        self.assertEqual(r, ['a', 'b', 'c', 'd', 'r'])
        # sort s | uniq -d
        r = [k for k, g in groupby(sorted(s)) if list(islice(g,1,2))]
        self.assertEqual(r, ['a', 'b', 'r'])
        # sort s | uniq -c
        r = [(len(list(g)), k) for k, g in groupby(sorted(s))]
        self.assertEqual(r, [(5, 'a'), (2, 'b'), (1, 'c'), (1, 'd'), (2, 'r')])
        # sort s | uniq -c | sort -rn | head -3
        r = sorted([(len(list(g)) , k) for k, g in groupby(sorted(s))], reverse=True)[:3]
        self.assertEqual(r, [(5, 'a'), (2, 'r'), (2, 'b')])

        # iter.__next__ failure
        class ExpectedError(Exception):
            pass
        def delayed_raise(n=0):
            for i in range(n):
                yield 'yo'
            raise ExpectedError
        def gulp(iterable, keyp=None, func=list):
            return [func(g) for k, g in groupby(iterable, keyp)]

        # iter.__next__ failure on outer object
        self.assertRaises(ExpectedError, gulp, delayed_raise(0))
        # iter.__next__ failure on inner object
        self.assertRaises(ExpectedError, gulp, delayed_raise(1))

        # __eq__ failure
        class DummyCmp:
            def __eq__(self, dst):
                raise ExpectedError
        s = [DummyCmp(), DummyCmp(), None]

        # __eq__ failure on outer object
        self.assertRaises(ExpectedError, gulp, s, func=id)
        # __eq__ failure on inner object
        self.assertRaises(ExpectedError, gulp, s)

        # keyfunc failure
        def keyfunc(obj):
            if keyfunc.skip > 0:
                keyfunc.skip -= 1
                return obj
            else:
                raise ExpectedError

        # keyfunc failure on outer object
        keyfunc.skip = 0
        self.assertRaises(ExpectedError, gulp, [None], keyfunc)
        keyfunc.skip = 1
        self.assertRaises(ExpectedError, gulp, [None, None], keyfunc)

        data = [None, None, None, 20]
        assert list(map(lambda x: x[0], list(groupby(data)))) == [None, 20]

    def test_groupby_eq_advances_grouper(self):
        # The key's __eq__ advances the same grouper while the grouper compares keys (bpo-30347)
        g = None
        calls = 0
        inner = []

        class K:
            def __init__(self, v):
                pass

            def __eq__(self, other):
                nonlocal calls
                calls += 1
                if calls == 1:
                    inner.append(next(g, "inner default"))
                return True

        g = next(groupby(range(10), K))[1]
        self.assertEqual(next(g, "outer default"), 0)
        self.assertEqual(next(g, "outer default"), "outer default")
        self.assertEqual(inner, [1])

    def test_generators(self):
        # test that generators are accepted like input values

        def g(seqn):
            for i in seqn:
                yield i

        def g2(seqn):
            for i in seqn:
                yield (i, i)

        self.assertEqual(list(accumulate(g([1,2]))), [1, 3])
        self.assertEqual(list(chain(g([1,2]), g([3,4]))), [1, 2, 3, 4])
        self.assertEqual(list(combinations(g([1,2]), 2)), [(1, 2)])
        self.assertEqual(list(combinations_with_replacement(g([1,2]), 2)), [(1, 1), (1, 2), (2, 2)])
        self.assertEqual(list(dropwhile(lambda a:0, g([1,2]))), [1, 2])
        self.assertEqual(list(filterfalse(lambda a:0, g([1,2]))), [1, 2])
        self.assertEqual(list(groupby(g([1,2])))[0][0], 1)
        self.assertEqual(list(islice(g([1,2,3]),2)), [1, 2])
        self.assertEqual(list(permutations(g([1,2]), 2)), [(1, 2), (2, 1)])
        self.assertEqual(list(product(g([1,2]), repeat=2)), [(1, 1), (1, 2), (2, 1), (2, 2)])
        self.assertEqual(list(starmap(pow, g2([2,3]))), [4, 27])
        c = cycle(g([1,2]))
        self.assertEqual(next(c), 1)
        self.assertEqual(list(takewhile(lambda a:a, g([1,2]))), [1, 2])
        self.assertEqual(list(tee(g([1, 2]))[0]), [1, 2])
        self.assertEqual(list(zip_longest(g2([2,3]))), [((2, 2),), ((3, 3),)])

    def _test_combinatorics_bytes(self, func, *args):
        for sequence_type in (bytes, bytearray):
            for values in ([], list(range(256))):
                with self.subTest(sequence_type=sequence_type, size=len(values), func=func):
                    result = list(func(sequence_type(values), *args))
                    self.assertEqual(result, [(value,) for value in values])
                    for value, in result:
                        self.assertIs(type(value), int)

    def test_combinatorics_bytes(self):
        self._test_combinatorics_bytes(product)
        self._test_combinatorics_bytes(permutations, 1)
        self._test_combinatorics_bytes(combinations, 1)
        self._test_combinatorics_bytes(combinations_with_replacement, 1)

    def _test_combinatorics_bytes_pairs(self, func, *args, **kwargs):
        values = [0, 127, 128, 129, 255]
        for sequence_type in (bytes, bytearray):
            with self.subTest(sequence_type=sequence_type, func=func):
                self.assertEqual(list(func(sequence_type(values), *args, **kwargs)),
                                 list(func(values, *args, **kwargs)))

    def test_combinatorics_bytes_pairs(self):
        self._test_combinatorics_bytes_pairs(product, repeat=2)
        self._test_combinatorics_bytes_pairs(permutations, 2)
        self._test_combinatorics_bytes_pairs(combinations, 2)
        self._test_combinatorics_bytes_pairs(combinations_with_replacement, 2)

    def test_product_repeat_index(self):
        class Index:
            def __init__(self, value):
                self.value = value

            def __index__(self):
                return self.value

        self.assertEqual(list(product([1, 2], repeat=Index(2))), [(1, 1), (1, 2), (2, 1), (2, 2)])
        self.assertEqual(list(product([1, 2], repeat=Index(0))), [()])
        self.assertRaises(ValueError, product, [1, 2], repeat=Index(-1))
        self.assertRaises(ValueError, product, [1, 2], repeat=-1)
        self.assertRaises(TypeError, product, [1, 2], repeat=None)
        self.assertRaises(TypeError, product, [1, 2], repeat=object())

    def test_islice_negative_stop(self):
        self.assertRaises(ValueError, islice, count(), -1)
        self.assertRaises(ValueError, islice, count(), 0, -1)

    @unittest.skipIf(sys.implementation.name == 'cpython' and sys.version_info[0:2] < (3, 10), "skipping for cPython versions < 3.10")
    def test_pairwise_drained(self):
        p = pairwise("abcd")
        self.assertEqual(list(p), [('a', 'b'), ('b', 'c'), ('c', 'd')])
        self.assertEqual(list(p), [])


class CountTests(unittest.TestCase):

    def test_count_rejects_none_start(self):
        self.assertRaises(TypeError, count, None)
        self.assertRaises(TypeError, count, start=None)

    def test_count_rejects_none_step(self):
        self.assertRaises(TypeError, count, 0, None)
        self.assertRaises(TypeError, count, step=None)

    def test_count_defaults(self):
        c = count()
        self.assertEqual(next(c), 0)
        self.assertEqual(next(c), 1)
        c = count(5)
        self.assertEqual(next(c), 5)
        self.assertEqual(next(c), 6)


class TeeDataObjectTests(unittest.TestCase):

    def test_teedataobject_rejects_none_values(self):
        self.assertRaises(TypeError, itertools._tee_dataobject, iter([]), None, None)
        self.assertRaises(TypeError, itertools._tee_dataobject, iter([]), None, 5)

    def test_teedataobject_requires_three_arguments(self):
        self.assertRaises(TypeError, itertools._tee_dataobject)
        self.assertRaises(TypeError, itertools._tee_dataobject, 1)
        self.assertRaises(TypeError, itertools._tee_dataobject, iter([]), [])

    def test_teedataobject_list_values(self):
        t = itertools._tee_dataobject(iter([]), [1, 2], None)
        self.assertIs(type(t), itertools._tee_dataobject)


class CountIntSubclassStartTests(unittest.TestCase):
    def test_bool_start_with_default_step(self):
        c = count(True)
        self.assertEqual(repr(c), 'count(1)')
        self.assertIs(type(next(c)), int)

    def test_bool_start_with_other_step(self):
        c = count(True, 2)
        self.assertEqual(repr(c), 'count(True, 2)')
        self.assertIs(next(c), True)

    def test_int_subclass_step_one_is_not_added(self):
        class RaisingAdd(int):
            def __add__(self, other):
                raise RuntimeError

            def __radd__(self, other):
                raise RuntimeError

        c = count(RaisingAdd(0), RaisingAdd(1))
        self.assertEqual(next(c), 0)
        self.assertEqual(next(c), 1)


class CombinationsArgumentOrderTests(unittest.TestCase):
    def test_combinations_reads_iterable_before_checking_r(self):
        self.assertRaises(TypeError, combinations, 1, -1)
        self.assertRaises(ValueError, combinations, [1], -1)

    def test_combinations_with_replacement_reads_iterable_before_checking_r(self):
        self.assertRaises(TypeError, combinations_with_replacement, 1, -1)
        self.assertRaises(ValueError, combinations_with_replacement, [1], -1)
