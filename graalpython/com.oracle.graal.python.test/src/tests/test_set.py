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

# ankitv 10/10/13
# Iterating by Sequence Index

import pickle
from collections.abc import MutableSet
from operator import length_hint

def assert_raises(err, fn, *args, **kwargs):
    raised = False
    try:
        fn(*args, **kwargs)
    except err:
        raised = True
    assert raised


class PassThru(Exception):
    pass


def check_pass_thru():
    raise PassThru
    yield 1


def test_set_or_union():
    s1 = {1, 2, 3}
    s2 = {4, 5, 6}
    s3 = {1, 2, 4}
    s4 = {1, 2, 3}

    sstr1 = {'a', 'b', 'c'}
    sstr2 = {'d', 'e', 'f'}
    sstr3 = {'a', 'b', 'd'}
    sstr4 = {'a', 'b', 'c'}

    or_result = s1 | s2
    union_result = s1.union(s2)
    assert or_result == {1, 2, 3, 4, 5, 6}
    assert union_result == {1, 2, 3, 4, 5, 6}

    or_result = s2 | s1
    union_result = s2.union(s1)
    assert or_result == {1, 2, 3, 4, 5, 6}
    assert union_result == {1, 2, 3, 4, 5, 6}

    or_result = sstr1 | sstr2
    union_result = sstr1.union(sstr2)
    assert or_result == {'a', 'b', 'c', 'd', 'e', 'f'}
    assert union_result == {'a', 'b', 'c', 'd', 'e', 'f'}

    or_result = s1 | sstr2
    union_result = s1.union(sstr2)
    assert or_result == {1, 2, 3, 'd', 'e', 'f'}
    assert union_result == {1, 2, 3, 'd', 'e', 'f'}

    or_result = sstr1 | s1
    union_result = sstr1.union(s1)
    assert or_result == {1, 2, 3, 'a', 'b', 'c'}
    assert union_result == {1, 2, 3, 'a', 'b', 'c'}

    or_result = s1 | s3
    union_result = s1.union(s3)
    assert or_result == {1, 2, 3, 4}
    assert union_result == {1, 2, 3, 4}

    or_result = s3 | s1
    union_result = s3.union(s1)
    assert or_result == {1, 2, 3, 4}
    assert union_result == {1, 2, 3, 4}

    or_result = sstr1 | sstr3
    union_result = sstr1.union(sstr3)
    assert or_result == {'a', 'b', 'c', 'd'}
    assert union_result == {'a', 'b', 'c', 'd'}

    or_result = sstr3 | sstr1
    union_result = sstr3.union(sstr1)
    assert or_result == {'a', 'b', 'c', 'd'}
    assert union_result == {'a', 'b', 'c', 'd'}

    or_result = s1 | sstr3
    union_result = s1.union(sstr3)
    assert or_result == {1, 2, 3, 'a', 'b', 'd'}
    assert union_result == {1, 2, 3, 'a', 'b', 'd'}

    or_result = sstr1 | s3
    union_result = sstr1.union(s3)
    assert or_result == {1, 2, 4, 'a', 'b', 'c'}
    assert union_result == {1, 2, 4, 'a', 'b', 'c'}

    or_result = s1 | s4
    union_result = s1.union(s4)
    assert or_result == {1, 2, 3}
    assert union_result == {1, 2, 3}

    or_result = s4 | s1
    union_result = s4.union(s1)
    assert or_result == {1, 2, 3}
    assert union_result == {1, 2, 3}

    or_result = sstr1 | sstr4
    union_result = sstr1.union(sstr4)
    assert or_result == {'a','b','c'}
    assert union_result == {'a','b','c'}

    or_result = sstr4 | sstr1
    union_result = sstr4.union(sstr1)
    assert or_result == {'a','b','c'}
    assert union_result == {'a','b','c'}

    assert frozenset((1,2)) | {1:2}.items() == {1, 2, (1, 2)}
    assert frozenset((1,2)) | {1:2}.keys() == {1, 2}

    assert frozenset(('a','b')) | {1:2}.keys() == {'a', 'b', 1}
    assert frozenset(('a','b')) | {1:2, 3:4}.keys() == {'a', 'b', 1, 3}
    assert frozenset((1,2)) | {'a':2, 'b':4}.keys() == {'a', 'b', 1, 2}

    assert {1,2} | {3:4, 5:6}.keys() == {1, 2, 3, 5}
    assert {3:4, 5:6}.keys() | {1,2} == {1, 2, 3, 5}
    assert {1,2} | {'a':1, 'b':2}.keys() == {1, 2, 'a', 'b'}
    assert {'a','b'} | {1:'c', 2:'d'}.keys() == {1, 2, 'a', 'b'}

def test_set_and():
    assert frozenset((1,2)) & {1:2}.items() == set()
    assert frozenset((1,2)) & {1:2}.keys() == {1}

def test_set_union():
    assert {1, 2, 3}.union({1: 'a', 2: 'b', 4: 'd'}) == {1, 2, 3, 4}
    assert {1, 2, 3}.union([2, 3, 4, 5]) == {1, 2, 3, 4, 5}
    assert {1, 2, 3}.union((3, 4, 5, 6)) == {1, 2, 3, 4, 5, 6}


def test_set_remove():
    s = {1, 2, 3}
    assert s == {1, 2, 3}
    s.remove(3)
    assert s == {1, 2}


def test_remove_and_discard_mutable_set_key():
    for method in (set.remove, set.discard):
        s = {frozenset({1})}
        method(s, {1})
        assert not s


def test_set_le():
    assert set("a") <= set("abc")


def test_difference():
    word = 'simsalabim'
    otherword = 'madagascar'
    letters = 'abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ'
    s = set(word)
    d = dict.fromkeys(word)

    i = s.difference(otherword)
    for c in letters:
        assert (c in i) == (c in d and c not in otherword)

    assert s == set(word)
    assert type(i) == set
    assert_raises(PassThru, s.difference, check_pass_thru())
    assert_raises(TypeError, s.difference, [[]])

    for C in set, frozenset, dict.fromkeys, str, list, tuple:
        assert set('abcba').difference(C('cdc')) == set('ab')
        assert set('abcba').difference(C('efgfe')) == set('abc')
        assert set('abcba').difference(C('ccb')) == set('a')
        assert set('abcba').difference(C('ef')) == set('abc')
        assert set('abcba').difference() == set('abc')
        assert set('abcba').difference(C('a'), C('b')) == set('c')


def test_difference_update():
    word = 'simsalabim'
    otherword = 'madagascar'
    letters = 'abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ'
    s = set(word)
    d = dict.fromkeys(word)


    retval = s.difference_update(otherword)
    assert retval == None

    for c in (word + otherword):
        if c in word and c not in otherword:
            assert c in s
        else:
            assert c not in s

    assert_raises(PassThru, s.difference_update, check_pass_thru())
    assert_raises(TypeError, s.difference_update, [[]])
    # assert_raises(TypeError, s.symmetric_difference_update, [[]])

    for p, q in (('cdc', 'ab'), ('efgfe', 'abc'), ('ccb', 'a'), ('ef', 'abc')):
        for C in set, frozenset, dict.fromkeys, str, list, tuple:
            s = set('abcba')
            assert s.difference_update(C(p)) == None
            assert s == set(q)

            s = set('abcdefghih')
            s.difference_update()
            assert s == set('abcdefghih')

            s = set('abcdefghih')
            s.difference_update(C('aba'))
            assert s == set('cdefghih')

            s = set('abcdefghih')
            s.difference_update(C('cdc'), C('aba'))
            assert s == set('efghih')


def test_sub_and_super():
    for thetype in [set, frozenset]:
        p, q, r = map(thetype, ['ab', 'abcde', 'def'])
        assert p < q
        assert p <= q
        assert q <= q
        assert q > p
        assert q >= p
        assert not q < r
        assert not q <= r
        assert not q > r
        assert not q >= r
        assert set('a').issubset('abc')
        assert set('abc').issuperset('a')
        assert not set('a').issubset('cbs')
        assert not set('cbs').issuperset('a')


def test_superset_subset():
    l = [1, 2, 3, 4]
    s = set(l)
    t = tuple(l)
    assert s.issuperset(s)
    assert s.issuperset(l)
    assert s.issuperset(t)
    assert s >= s
    assert_raises(TypeError, lambda: s >= l)
    assert_raises(TypeError, lambda: s >= t)

    assert s.issubset(s)
    assert s.issubset(l)
    assert s.issubset(t)
    assert s <= s
    assert_raises(TypeError, lambda: s <= l)
    assert_raises(TypeError, lambda: s <= t)


def test_intersection():
    word = 'simsalabim'
    otherword = 'madagascar'
    letters = 'abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ'
    s = set(word)
    d = dict.fromkeys(word)

    i = s.intersection(otherword)
    for c in letters:
        assert (c in i) == (c in d and c in otherword)

    assert s == set(word)
    # assert type(i) == set
    assert_raises(PassThru, s.intersection, check_pass_thru())

    for C in set, frozenset, dict.fromkeys, str, list, tuple:
        assert set('abcba').intersection(C('cdc')) == set('cc')
        assert set('abcba').intersection(C('efgfe')) == set('')
        assert set('abcba').intersection(C('ccb')) == set('bc')
        assert set('abcba').intersection(C('ef')) == set('')
        assert set('abcba').intersection(C('cbcf'), C('bag')) == set('b')

    # TODO: currently the id function behaves a bit differently than the one in cPython
    # s = set('abcba')
    # z = s.intersection()
    # if set == frozenset():
    #     assert id(s) == id(z)
    # else:
    #     assert id(s) != id(z)


def test_intersection_uses_smaller_set_keys():
    class Key:
        def __hash__(self):
            if not hashing_allowed:
                raise AssertionError("intersection must use the stored hashes")
            return 0

        def __eq__(self, other):
            return isinstance(other, Key)

    hashing_allowed = True
    large_key, small_key, tied_key = Key(), Key(), Key()
    large = {1, 2, large_key}
    frozen = frozenset(large)
    small = {small_key}
    tied = {tied_key}
    hashing_allowed = False

    assert next(iter(large.intersection(small))) is small_key
    assert next(iter(small.intersection(large))) is small_key
    assert next(iter(small.intersection(tied))) is tied_key
    assert next(iter(large.intersection(small, tied))) is tied_key
    result = frozen.intersection(small, tied)
    assert type(result) is frozenset
    assert next(iter(result)) is tied_key
    assert large.intersection_update(small) is None
    assert next(iter(large)) is small_key


def test_same_id():
    empty_ids = set([id(frozenset()) for i in range(100)])
    assert len(empty_ids) == 1

def test_init():
    s = {1, 2, 3}
    s.__init__({4})
    assert s == {4}
    s.__init__()
    assert s == set()

def test_init_dict_subclass_iter():
    calls = []

    class DictSubclass(dict):
        def __iter__(self):
            calls.append(self)
            return iter((1,))

    class InheritedIter(DictSubclass):
        pass

    for constructor in (set, frozenset):
        for cls in (DictSubclass, InheritedIter):
            for contents in ({}, {2: 'value'}):
                source = cls(contents)
                calls.clear()
                assert constructor(source) == {1}
                assert len(calls) == 1 and calls[0] is source
                assert source == contents


def test_init_dict_subclass_iter_errors():
    class RaisingIter(dict):
        def __iter__(self):
            raise ValueError('iteration failed')

    class DisabledIter(dict):
        __iter__ = None

    class InvalidIter(dict):
        def __iter__(self):
            return (1,)

    class UnhashableIter(dict):
        def __iter__(self):
            return iter(([],))

    for constructor in (set, frozenset):
        for cls, error in ((RaisingIter, ValueError), (DisabledIter, TypeError),
                           (InvalidIter, TypeError), (UnhashableIter, TypeError)):
            for contents in ({}, {2: 'value'}):
                assert_raises(error, constructor, cls(contents))


def test_init_dict_subclass_iter_changed():
    for constructor in (set, frozenset):
        class DictSubclass(dict):
            pass

        class InheritedIter(DictSubclass):
            pass

        source = InheritedIter({2: 'value'})

        def check(expected):
            for _ in range(5):
                assert constructor(source) == expected

        check({2})
        DictSubclass.__iter__ = lambda self: iter((1,))
        check({1})
        DictSubclass.__iter__ = dict.__iter__
        check({2})
        DictSubclass.__iter__ = None
        assert_raises(TypeError, constructor, source)
        del DictSubclass.__iter__
        check({2})


def test_init_dict_subclass_rehashes_keys():
    from collections import defaultdict

    class DictSubclass(dict):
        pass

    class Key:
        hash_calls = 0

        def __hash__(self):
            self.hash_calls += 1
            return 42

    for constructor in (set, frozenset):
        for cls in (dict, DictSubclass, defaultdict):
            key = Key()
            source = cls()
            source[key] = 'value'
            key.hash_calls = 0
            result = constructor(source)
            assert key.hash_calls == (0 if cls is dict else 1)
            assert len(result) == 1 and next(iter(result)) is key


def test_init_set_subclass_iter_ignored():
    for base in (set, frozenset):
        class SetSubclass(base):
            def __iter__(self):
                raise AssertionError('set subclass iterator must not be called')

        for constructor in (set, frozenset):
            def convert(source):
                return constructor(source)

            source = SetSubclass((2,))
            assert convert(source) == {2}
            # Exercise the specialization that replaces the set-only fast path.
            assert convert({3: None}) == {3}
            assert convert(source) == {2}


def test_init_set_subclass_does_not_rehash_keys():
    class Key:
        hash_calls = 0

        def __hash__(self):
            self.hash_calls += 1
            return 42

    for base in (set, frozenset):
        class SetSubclass(base):
            pass

        key = Key()
        source = SetSubclass((key,))
        for constructor in (set, frozenset):
            def convert(source):
                return constructor(source)

            for _ in range(2):
                key.hash_calls = 0
                result = convert(source)
                assert key.hash_calls == 0
                assert len(result) == 1 and next(iter(result)) is key
                assert convert({3: None}) == {3}


def test_rich_compare():
    class TestRichSetCompare:
        def __gt__(self, some_set):
            self.gt_called = True
            return False
        def __lt__(self, some_set):
            self.lt_called = True
            return False
        def __ge__(self, some_set):
            self.ge_called = True
            return False
        def __le__(self, some_set):
            self.le_called = True
            return False

    # This first tries the builtin rich set comparison, which doesn't know
    # how to handle the custom object. Upon returning NotImplemented, the
    # corresponding comparison on the right object is invoked.
    myset = {1, 2, 3}

    myobj = TestRichSetCompare()
    myset < myobj
    assert myobj.gt_called

    myobj = TestRichSetCompare()
    myset > myobj
    assert myobj.lt_called

    myobj = TestRichSetCompare()
    myset <= myobj
    assert myobj.ge_called

    myobj = TestRichSetCompare()
    myset >= myobj
    assert myobj.le_called


def test_pop():
    s = {1, 2, 3}
    l = []
    l.append(s.pop())
    l.append(s.pop())
    l.append(s.pop())
    assert set(l) == {1, 2, 3}
    try:
        s.pop()
    except BaseException as e:
        assert type(e) == KeyError, "expected KeyError, got %s" % type(e)


def test_set_delete():
    s = {1, 2, 3}
    assert s == {1, 2, 3}
    s.discard(3)
    assert s == {1, 2}

    # string keys
    s = {'a', 'b', 'c'}
    assert s == {'a', 'b', 'c'}
    s.discard('c')
    assert s == {'a', 'b'}


def test_literal():
    d = {"a": 1, "b": 2, "c": 3}
    e = {"uff": "foo"}
    assert {*d, *e} == {"a", "b", "c", "uff"}

    d = {}
    assert {*d} == set()


def test_hashable_frozenset():
    seq = list(range(10)) + list('abcdefg') + ['apple']
    key1 = frozenset(seq)
    key2 = frozenset(reversed(seq))
    assert key1 == key2
    assert not (id(key1) == id(key2))
    d = {key1: 42}
    assert hash(key1) == hash(key2)
    assert d[key2] == 42


def test_equality():
    s1 = {1, 2, 3}
    s2 = {1, 3}
    assert not s1 == s2
    assert not s2 == s1


def test_isdisjoint():
    x = {1, 2, 3}
    y = set()
    assert not x.isdisjoint(x)
    assert y.isdisjoint(y)
    assert {1, 2, 3}.isdisjoint({4, 5})
    assert {4, 5}.isdisjoint({1, 2, 3})
    assert not {1, 2, 3}.isdisjoint({4, 5, 1, 8})
    assert not {1, 2, 3, 4, 5, 6}.isdisjoint({4, 5})
    assert set().isdisjoint({4, 5})
    assert {4, 5}.isdisjoint(set())


def test_isdisjoint_customobjs():
    class MyIter:
        def __init__(self, length):
            self.index = length

        def __next__(self):
            if self.index == 0:
                raise StopIteration
            self.index -= 1
            return self.index

    class MySetWithIter(frozenset):
        def __init__(self, forward):
            frozenset.__init__(forward)

        def __iter__(self):
            return MyIter(4)

        def __len__(self):
            return 4

    # iterates over the custom set
    assert {10, 11}.isdisjoint(MySetWithIter({}))
    assert not {1, 2}.isdisjoint(MySetWithIter({}))

    # for 'self' we check the actual set elements, not what iterator gives
    assert MySetWithIter({}).isdisjoint({1,2})
    assert not MySetWithIter({1}).isdisjoint({1,2})
    assert MySetWithIter({10, 11, 12, 13}).isdisjoint({1,2})

    # with non-set object
    class NonSetWithIter:
        def __iter__(self):
            return MyIter(4)

        def __len__(self):
            return 4

    assert {10, 11}.isdisjoint(NonSetWithIter())
    assert {10, 11, 12, 13, 14}.isdisjoint(NonSetWithIter())
    assert not {1, 2}.isdisjoint(NonSetWithIter())
    assert not {1, 2, 3, 4, 5}.isdisjoint(NonSetWithIter())

def test_iter_changed_size():
    def just_iterate(it):
        for i in it:
            pass

    def iterate_and_update(it):
        for i in it:
            s.add(3)

    s = {1, 2}
    it = iter(s)
    s.pop()
    assert_raises(RuntimeError, just_iterate, it)

    s = {1, 2}
    assert_raises(RuntimeError, iterate_and_update, s)

def test_set_iterator_size_error_is_sticky():
    s = {1}
    iterator = iter(s)
    s.add(2)
    assert_raises(RuntimeError, next, iterator)
    s.remove(2)
    assert length_hint(iterator) == 0
    assert_raises(RuntimeError, next, iterator)
    assert_raises(RuntimeError, pickle.dumps, iterator)


# copied and modified test_collections.py#test_issue_4920
# the original will always fail on graalpython due to different set order
def test_MutableSet_pop():
    class MySet(MutableSet):
        __slots__=['__s']
        def __init__(self,items=None):
            if items is None:
                items=[]
            self.__s=set(items)
        def __contains__(self,v):
            return v in self.__s
        def __iter__(self):
            return iter(self.__s)
        def __len__(self):
            return len(self.__s)
        def add(self,v):
            result=v not in self.__s
            self.__s.add(v)
            return result
        def discard(self,v):
            result=v in self.__s
            self.__s.discard(v)
            return result
        def __repr__(self):
            return "MySet(%s)" % repr(list(self))
    l = [5,43]
    s = MySet(l)
    v1 = s.pop()
    assert v1 in l
    v2 = s.pop()
    assert v2 in l
    assert v1 != v2
    assert len(s) == 0

def test_inplace_ops_mutate():
    for op in ('-', '&', '|', '^'):
        s1 = {1, 2}
        s2 = {1, 3}
        v = {'a': s1, 'b': s2}
        exec(f"a {op}= b", v)
        assert v['a'] is s1
        assert s1 == eval(f"a {op} b", {'a': {1, 2}, 'b': {1, 3}})


def test_graal_4816():
    from copy import copy

    def do_something(numbers):
        assert len(numbers)

    foo = set([1, 2, 3, 4, 5, 6, 7, 8, 9])

    for _ in copy(foo):
        foo.pop()
        if foo:
            do_something(foo)

class TrackingKey:
    def __init__(self, id, hash=None):
        self.clear_observations()
        self.hash = hash
        self.id = id
    def __hash__(self):
        self.hash_calls += 1
        return self.hash if self.hash else hash(self.id)
    def __eq__(self, other):
        self.eq_calls += 1
        return self.id == getattr(other, 'id', other)
    def clear_observations(self):
        self.hash_calls = 0
        self.eq_calls = 0


def test_update_side_effects():
    key1 = TrackingKey('foo', hash=42)
    key2 = TrackingKey('bar', hash=42)
    d1 = {key1}
    l = [key2]
    key1.clear_observations()
    key2.clear_observations()
    d1.update(l)
    assert key1.eq_calls == 1
    assert key1.hash_calls == 0
    assert key2.eq_calls == 0
    assert key2.hash_calls == 1


def test_bin_ops_side_effects():
    def test_op(op, check):
        key1 = TrackingKey('foo', hash=42)
        key2 = TrackingKey('bar', hash=42)
        d1 = {key1}
        d2 = {key2}
        key1.clear_observations()
        key2.clear_observations()
        op(d1, d2)
        check(key1, key2)

    def key1_eq_call(key1, key2):
        assert key1.eq_calls == 1
        assert key1.hash_calls == 0
        assert key2.eq_calls == 0
        assert key2.hash_calls == 0

    import operator
    test_op(operator.__or__, key1_eq_call)
    test_op(operator.__ior__, key1_eq_call)
    test_op(operator.__and__, key1_eq_call)
    test_op(operator.__iand__, key1_eq_call)

    def symmetric_difference_check(key1, key2):
        assert key1.eq_calls == 0
        assert key1.hash_calls == 0
        assert key2.eq_calls == 2
        assert key2.hash_calls == 0

    test_op(set.symmetric_difference, symmetric_difference_check)
    test_op(operator.__xor__, symmetric_difference_check)

    def symmetric_difference_update_check(key1, key2):
        assert key1.eq_calls == 2
        assert key1.hash_calls == 0
        assert key2.eq_calls == 0
        assert key2.hash_calls == 0

    test_op(operator.__ixor__, symmetric_difference_update_check)
    test_op(set.symmetric_difference_update, symmetric_difference_update_check)

    # TODO: intersection, intersection_update


def test_symmetric_difference_dict_keys_side_effects():
    def test_op(op, check):
        key1 = TrackingKey('foo', hash=42)
        key2 = TrackingKey('bar', hash=42)
        s = {key1}
        d = {key2: 1}
        key1.clear_observations()
        key2.clear_observations()
        op(s, d.keys())
        check(key1, key2)

    def symmetric_difference_check(key1, key2):
        assert key1.eq_calls == 0
        assert key1.hash_calls == 0
        assert key2.eq_calls == 2
        assert key2.hash_calls == 1

    def symmetric_difference_update_check(key1, key2):
        assert key1.eq_calls == 2
        assert key1.hash_calls == 0
        assert key2.eq_calls == 0
        assert key2.hash_calls == 1

    test_op(set.symmetric_difference, symmetric_difference_check)
    test_op(set.symmetric_difference_update, symmetric_difference_update_check)


def test_symmetric_difference_update_empty_side_effects():
    key1 = TrackingKey('foo', hash=42)
    key2 = TrackingKey('bar', hash=42)
    s = {key1, key2}
    key1.clear_observations()
    key2.clear_observations()

    s.symmetric_difference_update(set())
    assert key1.eq_calls == 0
    assert key1.hash_calls == 0
    assert key2.eq_calls == 0
    assert key2.hash_calls == 0


def test_pop_side_effects():
    class TrackingKey:
        def __init__(self):
            self.hash_calls = 0
            self.eq_calls = 0
        def __hash__(self):
            self.hash_calls += 1
            return 42
        def __eq__(self, other):
            self.eq_calls += 1
            return True

    key = TrackingKey()
    s = {key, 'other_key'}
    assert key.hash_calls == 1
    assert key.eq_calls == 0, "first"

    val = s.pop()
    assert key.hash_calls == 1
    assert key.eq_calls == 0
    assert val == key


def test_set_iterator_reduce():
    s = {1, 2, 3}
    it = s.__iter__()
    id(it)
    it.__reduce__()
    assert [i for i in it] == [1, 2, 3]


def test_set_operations_return_builtin_set_for_subclass():
    class SetSubclass(set):
        pass

    s = SetSubclass([1, 2])
    other = {2, 3}

    assert type(s.copy()) is set
    assert type(s | other) is set
    assert type(other | s) is set
    assert type(s & other) is set
    assert type(s - other) is set
    assert type(s ^ other) is set
    assert type(s.union(other)) is set
    assert type(s.intersection(other)) is set
    assert type(s.difference(other)) is set
    assert type(s.symmetric_difference(other)) is set


def test_frozenset_operations_return_builtin_frozenset_for_subclass():
    class FrozenSetSubclass(frozenset):
        pass

    f = FrozenSetSubclass([1, 2])
    other = {2, 3}

    assert type(f.copy()) is frozenset
    assert type(f | other) is frozenset
    assert type(f & other) is frozenset
    assert type(f - other) is frozenset
    assert type(f ^ other) is frozenset
    assert type(f.union(other)) is frozenset
    assert type(f.intersection(other)) is frozenset
    assert type(f.difference(other)) is frozenset
    assert type(f.symmetric_difference(other)) is frozenset


def test_frozenset_constructor_copies_subclass_instance():
    class FrozenSetSubclass(frozenset):
        pass

    f = FrozenSetSubclass([1, 2])
    result = frozenset(f)
    assert type(result) is frozenset
    assert result == frozenset([1, 2])

    exact = frozenset([1, 2])
    assert frozenset(exact) is exact


def test_set_retries_after_equality_replaces_storage():
    class Key:
        on_eq = None

        def __hash__(self):
            return -2

        def __eq__(self, other):
            callback = self.on_eq
            if callback is not None:
                self.on_eq = None
                callback()
            return isinstance(other, Key)

    for operation, present in (
        (lambda s, key: s.update({key}), True),
        (lambda s, key: s.symmetric_difference_update({key}), False),
    ):
        stored_key = Key()
        new_key = Key()
        s = {stored_key}

        def grow():
            s.update(range(64))

        stored_key.on_eq = grow
        operation(s, new_key)
        assert s.issuperset(range(64))
        assert (new_key in s) == present


def test_set_operations_follow_storage_replaced_during_comparison():
    class Key:
        on_eq = None

        def __hash__(self):
            return -2

        def __eq__(self, other):
            callback = self.on_eq
            if callback is not None:
                self.on_eq = None
                callback()
            return isinstance(other, Key)

    for operation, clears_left, expected in (
        (set.issubset, False, False),
        (set.isdisjoint, True, True),
        (lambda a, b: len(a & b), True, 0),
        (lambda a, b: len(a - b), False, 1),
    ):
        left_key, right_key = Key(), Key()
        left, right = {left_key}, {right_key}
        if clears_left:
            left_key.on_eq = left.clear
        else:
            right_key.on_eq = right.clear
        assert operation(left, right) == expected
        assert not (left if clears_left else right)

    for operation in (set.difference_update, set.__isub__):
        left_key = Key()
        left, right = {left_key}, {Key()}
        left_key.on_eq = lambda: left.add(42)
        operation(left, right)
        assert left == {42}


def test_set_difference_update_follows_replaced_operand():
    class Key:
        on_eq = None

        def __hash__(self):
            return 0

        def __eq__(self, other):
            if self.on_eq is not None:
                self.on_eq()
            return isinstance(other, Key)

    for operation in (set.difference_update, set.__isub__):
        for replacement in ((), (0, 2)):
            key = Key()
            left, right = {key, 1, 2}, {Key(), 1}

            def replace():
                right.clear()
                right.update(replacement)

            key.on_eq = replace
            operation(left, right)
            assert right == set(replacement)
            assert left == ({1} if replacement else {1, 2})
