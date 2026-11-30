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

import unittest
import os, sys
import random
import fractions

from math import isnan, copysign, ldexp

INF = float("inf")
NAN = float("nan")

toHex = float.hex

class BasicTests(unittest.TestCase):

    def test_format_precision_near_int_max(self):
        for precision in (2**31 - 1, 2**31 - 1024):
            for code in "fFeEgG":
                spec = f".{precision}{code}"
                for value in (0.0, 1e300, INF, NAN):
                    with self.subTest(precision=precision, code=code, value=value):
                        with self.assertRaisesRegex(ValueError, "precision too big"):
                            format(value, spec)
                        with self.assertRaisesRegex(ValueError, "precision too big"):
                            format(complex(value), spec)
                        with self.assertRaisesRegex(ValueError, "precision too big"):
                            ("%" + spec) % value
                        with self.assertRaisesRegex(ValueError, "precision too big"):
                            ("%" + spec).encode() % value

    def test_floor_divmod_rounding(self):
        cases = [
            (1.0, 0.1, 9.0, 0.09999999999999995),
            (-1.0, -0.1, 9.0, -0.09999999999999995),
            (-1.0, 0.1, -10.0, 5.551115123125783e-17),
            (1.0, -0.1, -10.0, -5.551115123125783e-17),
            (-32.0, -0.8, 39.0, -0.7999999999999983),
            (1, 0.1, 9.0, 0.09999999999999995),
            (1.0, 3, 0.0, 1.0),
            (1.0, 0.25, 4.0, 0.0),
            (1.0, -0.25, -4.0, -0.0),
            # The quotient derived from the remainder is 6.999999999999999.
            (54.3632596643497, 7.401038915431183, 7.0, 2.5559872563314165),
            (1e308, 1e-308, INF, 3.498445546245627e-309),
        ]
        for a, b, q, r in cases:
            with self.subTest(a=a, b=b):
                self.assertEqual(a // b, q)
                self.assertEqual(float.__floordiv__(float(a), b), q)
                self.assertEqual(a % b, r)
                self.assertEqual(divmod(a, b), (q, r))
                self.assertIs(type(a // b), float)
                if q != INF:
                    self.assertAlmostEqual(q * b + r, a)

    def test_floor_divmod_signed_zero(self):
        for a in (0.0, -0.0, 1.0, -1.0, 1e-300, -1e-300):
            for b in (2.0, -2.0, 1e300, -1e300, INF, -INF):
                with self.subTest(a=a, b=b):
                    expected_q = -1.0 if a != 0.0 and (a < 0) != (b < 0) else copysign(0.0, a / b)
                    q, r = divmod(a, b)
                    self.assertEqual(q, expected_q)
                    self.assertEqual(a // b, expected_q)
                    self.assertEqual(copysign(1.0, q), copysign(1.0, expected_q))
                    self.assertEqual(copysign(1.0, a // b), copysign(1.0, expected_q))
                    self.assertEqual(r, a % b)
                    self.assertEqual(copysign(1.0, r), copysign(1.0, b))

    def test_floor_divmod_nonfinite(self):
        for a in (INF, -INF, NAN):
            for b in (1.0, -1.0, INF, -INF, NAN):
                with self.subTest(a=a, b=b):
                    self.assertTrue(isnan(a // b))
                    q, r = divmod(a, b)
                    self.assertTrue(isnan(q))
                    self.assertTrue(isnan(r))
        for a in (0.0, 1.0, -1.0):
            self.assertTrue(isnan(a // NAN))
            q, r = divmod(a, NAN)
            self.assertTrue(isnan(q))
            self.assertTrue(isnan(r))

    def test_floor_divmod_zero_divisor(self):
        for a in (0.0, 1.0, -1.0, INF, NAN):
            for b in (0.0, -0.0):
                with self.subTest(a=a, b=b):
                    with self.assertRaises(ZeroDivisionError):
                        a // b
                    with self.assertRaises(ZeroDivisionError):
                        divmod(a, b)

    def test_is_integer(self):
        assert not (3.14).is_integer()
        assert not (-3.14).is_integer()
        assert (3.0).is_integer()
        assert (-3.0).is_integer()
        assert (0.0).is_integer()
        assert (-0.0).is_integer()
        assert (-6.642122310788808 * 10**250).is_integer()
        assert not (2**52 - 1 + 0.5).is_integer()
        # for doubles this big, all representable values are integers...
        assert (2**52 + 0.5).is_integer()

    def test_pow_overflow(self):
        self.assertRaises(OverflowError, pow, 10.0, 400)
        self.assertRaises(OverflowError, pow, 10.0, 400.0)
        self.assertRaises(OverflowError, pow, -1e308, 3.0)
        self.assertEqual(pow(INF, 2.0), INF)
        self.assertEqual(pow(2.0, INF), INF)

    def test_rounding(self):
        assert round(1.123, 0) == 1
        assert round(1.123, 1) == 1.1
        assert round(1.123, 2) == 1.12
        assert round(1.123, 3) == 1.123
        assert round(1.123, 100) == 1.123
        assert round(1e23) == 99999999999999991611392
        assert round(-1e23) == -99999999999999991611392
        assert round(8.98846567431158e307) == 2**1023
        import sys
        if sys.version_info.minor >= 6:
            assert 1.123.__round__(None) == 1
            assert round(1.123, None) == 1
        assert round(1.123) == 1
        try:
            round(1.123, 1.0)
        except TypeError:
            pass
        else:
            assert False, "rounding with a float should have raised"

    def test___round__(self):
        assert 1.123.__round__(0) == 1
        assert 1.123.__round__(1) == 1.1
        assert 1.123.__round__(2) == 1.12
        assert 1.123.__round__(3) == 1.123
        assert 1.123.__round__(100) == 1.123
        import sys
        if sys.version_info.minor >= 6:
            assert 1.123.__round__(None) == 1
        assert 1.123.__round__() == 1
        try:
            1.123.__round__(1.0)
        except TypeError:
            pass
        else:
            assert False, "rounding with a float should have raised"

        class F:
            pass

        setattr(F, "__round__", round)
        try:
            round(F())
        except TypeError:
            pass
        else:
            assert False, "rounding with a non-float should have raised"

        class F(float):
            pass

        setattr(F, "__round__", round)
        try:
            round(F(4.2))
        except TypeError:
            pass
        else:
            assert False, "rounding with only 1 arg should have raised"

        round(F(4.2), 1)

        def r(o):
            return(42)

        setattr(F, "__round__", r)
        assert round(F(4.2)) == 42

        l = []
        def r(arg1, arg2):
            l.append(arg1)
            l.append(arg2)
            return(42)

        setattr(F, "__round__", r)
        assert round(F(4.2), 2) == 42
        assert l[0] == 4.2
        assert l[1] == 2

    def test_magic_rounding(self):
        class C():
            def __round__(x, n):
                return n

        assert round(C(), 1) == 1
        a = object()
        assert round(C(), a) == a

    def test_round_missing_special_method(self):
        class MissingRound:
            def __getattr__(self, name):
                if name == "__round__":
                    return lambda *args: 42
                raise AttributeError(name)

        with self.assertRaisesRegex(TypeError, "__round__"):
            round(MissingRound())

    def test_round_returns_notimplemented(self):
        class NotImplementedRound:
            def __round__(self, *args):
                return NotImplemented

        assert round(NotImplementedRound()) is NotImplemented

    def test_create(self):
        class Obj:
            def __float__(self):
                return 1.123
        class Indexable:
            def __index__(self):
                return 4
        assert [float(x) for x in [Obj(), b"0.123"]] == [1.123, 0.123]
        if sys.version_info >= (3, 8, 0):
            assert float(Indexable()) == 4.0

        assert float(99) == 99
        assert float(999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999) == 1e+132
        assert float(b"0.001") == 0.001
        assert float("0.001") == 0.001


    def test_hex(self):
        data = [
            ('nan', 'nan'),
            ('+nan', 'nan'),
            ('-nan', 'nan'),
            ('inf', 'inf'),
            ('infinity', 'inf'),
            ('-infinity', '-inf'),
            ('-inf', '-inf'),
            (0, '0x0.0p+0'),
            (False, '0x0.0p+0'),
            (1, '0x1.0000000000000p+0'),
            (True, '0x1.0000000000000p+0'),
            (-1, '-0x1.0000000000000p+0'),
            (6227020800, '0x1.7328cc0000000p+32'),
            (265252859812191058636308480000000, '0x1.a27ec6e1f2d0dp+107'),
            (1.23e167,  '0x1.0afdd4e03e082p+555')
        ]
        for input, expected in data:
            f = float(input)
            self.assertEqual(toHex(f), expected);

    def test_nan(self):
        self.assertNotEqual(NAN, NAN)
        self.assertNotEqual(float('nan'), float('nan'))
        self.assertTrue(NAN is NAN)

    def test_floatasratio(self):
        for f, ratio in [
                (0.875, (7, 8)),
                (-0.875, (-7, 8)),
                (0.0, (0, 1)),
                (11.5, (23, 2)),
            ]:
            self.assertEqual(f.as_integer_ratio(), ratio)

        for i in range(10000):
            f = random.random()
            f *= 10 ** random.randint(-100, 100)
            n, d = f.as_integer_ratio()
            self.assertEqual(float(n).__truediv__(d), f)

        R = fractions.Fraction
        self.assertEqual(R(0, 1),
                         R(*float(0.0).as_integer_ratio()))
        self.assertEqual(R(5, 2),
                         R(*float(2.5).as_integer_ratio()))
        self.assertEqual(R(1, 2),
                         R(*float(0.5).as_integer_ratio()))
        self.assertEqual(R(4728779608739021, 2251799813685248),
                         R(*float(2.1).as_integer_ratio()))
        self.assertEqual(R(-4728779608739021, 2251799813685248),
                         R(*float(-2.1).as_integer_ratio()))
        self.assertEqual(R(-2100, 1),
                         R(*float(-2100.0).as_integer_ratio()))

        self.assertRaises(OverflowError, float('inf').as_integer_ratio)
        self.assertRaises(OverflowError, float('-inf').as_integer_ratio)
        self.assertRaises(ValueError, float('nan').as_integer_ratio)

    def test_compare(self):
        i = 2**53 + 1
        f = float(i)
        self.assertFalse(f == i)
        self.assertTrue(f != i)
        self.assertTrue(f < i)
        self.assertTrue(f <= i)
        self.assertFalse(f > i)
        self.assertFalse(f >= i)
        self.assertFalse(i == f)
        self.assertTrue(i != f)
        self.assertFalse(i < f)
        self.assertFalse(i <= f)
        self.assertTrue(i > f)
        self.assertTrue(i >= f)

    def test_compare_infinite(self):
        nan = float('nan')
        inf = float('inf')
        ninf = float('-inf')
        positives = [0.0, 1.0, 1, 1125899906842624, 1 << 100]
        negatives = [-x for x in positives]
        for num in [nan, inf, ninf, *positives, *negatives]:
            self.assertFalse(nan == num)
            self.assertTrue(nan != num)
            self.assertFalse(nan < num)
            self.assertFalse(nan <= num)
            self.assertFalse(nan > num)
            self.assertFalse(nan >= num)
            self.assertFalse(num == nan)
            self.assertTrue(num != nan)
            self.assertFalse(num < nan)
            self.assertFalse(num <= nan)
            self.assertFalse(num > nan)
            self.assertFalse(num >= nan)

        self.assertTrue(inf == inf)
        self.assertFalse(inf != inf)
        for num in [ninf, *positives, *negatives]:
            self.assertFalse(inf == num)
            self.assertFalse(num == inf)
            self.assertTrue(inf != num)
            self.assertTrue(num != inf)
            self.assertTrue(inf > num)
            self.assertTrue(inf >= num)
            self.assertFalse(inf < num)
            self.assertFalse(inf <= num)
            self.assertFalse(num > inf)
            self.assertFalse(num >= inf)
            self.assertTrue(num < inf)
            self.assertTrue(num <= inf)

        self.assertTrue(ninf == ninf)
        self.assertFalse(ninf != ninf)
        for num in [*positives, *negatives]:
            self.assertFalse(ninf == num)
            self.assertFalse(num == ninf)
            self.assertTrue(ninf != num)
            self.assertTrue(num != ninf)
            self.assertFalse(ninf > num)
            self.assertFalse(ninf >= num)
            self.assertTrue(ninf < num)
            self.assertTrue(ninf <= num)
            self.assertTrue(num > ninf)
            self.assertTrue(num >= ninf)
            self.assertFalse(num < ninf)
            self.assertFalse(num <= ninf)

    def test_too_large_exponent(self):
        self.assertEqual(float(9.6652344473471409e+13020482957104346813665225475455405808065502685256002111130525326263065544707062128277904331411231482727389186536355106830667631510992459549990606158658919), float('inf'))


fromHex = float.fromhex

class HexFloatTests(unittest.TestCase):
    MAX = fromHex('0x.fffffffffffff8p+1024')  # max normal
    MIN = fromHex('0x1p-1022')                # min normal
    TINY = fromHex('0x0.0000000000001p-1022') # min subnormal
    EPS = fromHex('0x0.0000000000001p0') # diff between 1.0 and next float up

    def identical(self, x, y):
        # check that floats x and y are identical, or that both
        # are NaNs
        if isnan(x) or isnan(y):
            if isnan(x) == isnan(y):
                return
        elif x == y and (x != 0.0 or copysign(1.0, x) == copysign(1.0, y)):
            return
        print('spatne %r not identical to %r' % (x, y))
        self.fail('%r not identical to %r' % (x, y))

    def test_ends(self):
        self.identical(self.MIN, ldexp(1.0, -1022))
        self.identical(self.TINY, ldexp(1.0, -1074))
        self.identical(self.EPS, ldexp(1.0, -52))
        self.identical(self.MAX, 2.*(ldexp(1.0, 1023) - ldexp(1.0, 970)))

    def test_invalid_inputs(self):
        invalid_inputs = [
            'infi',   # misspelt infinities and nans
            '-Infinit',
            '++inf',
            '-+Inf',
            '--nan',
            '+-NaN',
            'snan',
            'NaNs',
            'nna',
            'an',
            'nf',
            'nfinity',
            'inity',
            'iinity',
            '0xnan',
            '',
            ' ',
            'x1.0p0',
            '0xX1.0p0',
            '+ 0x1.0p0', # internal whitespace
            '- 0x1.0p0',
            '0 x1.0p0',
            '0x 1.0p0',
            '0x1 2.0p0',
            '+0x1 .0p0',
            '0x1. 0p0',
            '-0x1.0 1p0',
            '-0x1.0 p0',
            '+0x1.0p +0',
            '0x1.0p -0',
            '0x1.0p 0',
            '+0x1.0p+ 0',
            '-0x1.0p- 0',
            '++0x1.0p-0', # double signs
            '--0x1.0p0',
            '+-0x1.0p+0',
            '-+0x1.0p0',
            '0x1.0p++0',
            '+0x1.0p+-0',
            '-0x1.0p-+0',
            '0x1.0p--0',
            '0x1.0.p0',
            '0x.p0', # no hex digits before or after point
            '0x1,p0', # wrong decimal point character
            '0x1pa',
            '0x1p\uff10',  # fullwidth Unicode digits
            '\uff10x1p0',
            '0x\uff11p0',
            '0x1.\uff10p0',
            '0x1p0 \n 0x2p0',
            '0x1p0\0 0x1p0',  # embedded null byte is not end of string
            ]
        for x in invalid_inputs:
            try:
                result = fromHex(x)
            except ValueError:
                pass
            else:
                self.fail('Expected float.fromhex(%r) to raise ValueError; '
                          'got %r instead' % (x, result))


    def test_whitespace(self):
        value_pairs = [
            ('inf', INF),
            ('-Infinity', -INF),
            ('nan', NAN),
            ('1.0', 1.0),
            ('-0x.2', -0.125),
            ('0.0', 0.0)
            ]
        whitespace = [
            '',
            ' ',
            '\t',
            '\n',
            '\n \t',
            '\f',
            # TODO fix in our implementation
            #'\v',
            '\r'
            ]
        for inp, expected in value_pairs:
            for lead in whitespace:
                for trail in whitespace:
                    got = fromHex(lead + inp + trail)
                    self.identical(got, expected)


    def test_from_hex(self):
        MIN = self.MIN;
        MAX = self.MAX;
        TINY = self.TINY;
        EPS = self.EPS;

        # two spellings of infinity, with optional signs; case-insensitive
        self.identical(fromHex('inf'), INF)
        self.identical(fromHex('+Inf'), INF)
        self.identical(fromHex('-INF'), -INF)
        self.identical(fromHex('iNf'), INF)
        self.identical(fromHex('Infinity'), INF)
        self.identical(fromHex('+INFINITY'), INF)
        self.identical(fromHex('-infinity'), -INF)
        self.identical(fromHex('-iNFiNitY'), -INF)

        # nans with optional sign; case insensitive
        self.identical(fromHex('nan'), NAN)
        self.identical(fromHex('+NaN'), NAN)
        self.identical(fromHex('-NaN'), NAN)
        self.identical(fromHex('-nAN'), NAN)

        # variations in input format
        self.identical(fromHex('1'), 1.0)
        self.identical(fromHex('+1'), 1.0)
        self.identical(fromHex('1.'), 1.0)
        self.identical(fromHex('1.0'), 1.0)
        self.identical(fromHex('1.0p0'), 1.0)
        self.identical(fromHex('01'), 1.0)
        self.identical(fromHex('01.'), 1.0)
        self.identical(fromHex('0x1'), 1.0)
        self.identical(fromHex('0x1.'), 1.0)
        self.identical(fromHex('0x1.0'), 1.0)
        self.identical(fromHex('+0x1.0'), 1.0)
        self.identical(fromHex('0x1p0'), 1.0)
        self.identical(fromHex('0X1p0'), 1.0)
        self.identical(fromHex('0X1P0'), 1.0)
        self.identical(fromHex('0x1P0'), 1.0)
        self.identical(fromHex('0x1.p0'), 1.0)
        self.identical(fromHex('0x1.0p0'), 1.0)
        self.identical(fromHex('0x.1p4'), 1.0)
        self.identical(fromHex('0x.1p04'), 1.0)
        self.identical(fromHex('0x.1p004'), 1.0)
        self.identical(fromHex('0x1p+0'), 1.0)
        self.identical(fromHex('0x1P-0'), 1.0)
        self.identical(fromHex('+0x1p0'), 1.0)
        self.identical(fromHex('0x01p0'), 1.0)
        self.identical(fromHex('0x1p00'), 1.0)
        self.identical(fromHex(' 0x1p0 '), 1.0)
        self.identical(fromHex('\n 0x1p0'), 1.0)
        self.identical(fromHex('0x1p0 \t'), 1.0)
        self.identical(fromHex('0xap0'), 10.0)
        self.identical(fromHex('0xAp0'), 10.0)
        self.identical(fromHex('0xaP0'), 10.0)
        self.identical(fromHex('0xAP0'), 10.0)
        self.identical(fromHex('0xbep0'), 190.0)
        self.identical(fromHex('0xBep0'), 190.0)
        self.identical(fromHex('0xbEp0'), 190.0)
        self.identical(fromHex('0XBE0P-4'), 190.0)
        self.identical(fromHex('0xBEp0'), 190.0)
        self.identical(fromHex('0xB.Ep4'), 190.0)
        self.identical(fromHex('0x.BEp8'), 190.0)
        self.identical(fromHex('0x.0BEp12'), 190.0)

        # moving the point around
        pi = fromHex('0x1.921fb54442d18p1')
        self.identical(fromHex('0x.006487ed5110b46p11'), pi)
        self.identical(fromHex('0x.00c90fdaa22168cp10'), pi)
        self.identical(fromHex('0x.01921fb54442d18p9'), pi)
        self.identical(fromHex('0x.03243f6a8885a3p8'), pi)
        self.identical(fromHex('0x.06487ed5110b46p7'), pi)
        self.identical(fromHex('0x.0c90fdaa22168cp6'), pi)
        self.identical(fromHex('0x.1921fb54442d18p5'), pi)
        self.identical(fromHex('0x.3243f6a8885a3p4'), pi)
        self.identical(fromHex('0x.6487ed5110b46p3'), pi)
        self.identical(fromHex('0x.c90fdaa22168cp2'), pi)
        self.identical(fromHex('0x1.921fb54442d18p1'), pi)
        self.identical(fromHex('0x3.243f6a8885a3p0'), pi)
        self.identical(fromHex('0x6.487ed5110b46p-1'), pi)
        self.identical(fromHex('0xc.90fdaa22168cp-2'), pi)
        self.identical(fromHex('0x19.21fb54442d18p-3'), pi)
        self.identical(fromHex('0x32.43f6a8885a3p-4'), pi)
        self.identical(fromHex('0x64.87ed5110b46p-5'), pi)
        self.identical(fromHex('0xc9.0fdaa22168cp-6'), pi)
        self.identical(fromHex('0x192.1fb54442d18p-7'), pi)
        self.identical(fromHex('0x324.3f6a8885a3p-8'), pi)
        self.identical(fromHex('0x648.7ed5110b46p-9'), pi)
        self.identical(fromHex('0xc90.fdaa22168cp-10'), pi)
        self.identical(fromHex('0x1921.fb54442d18p-11'), pi)
        # ...
        self.identical(fromHex('0x1921fb54442d1.8p-47'), pi)
        self.identical(fromHex('0x3243f6a8885a3p-48'), pi)
        self.identical(fromHex('0x6487ed5110b46p-49'), pi)
        self.identical(fromHex('0xc90fdaa22168cp-50'), pi)
        self.identical(fromHex('0x1921fb54442d18p-51'), pi)
        self.identical(fromHex('0x3243f6a8885a30p-52'), pi)
        self.identical(fromHex('0x6487ed5110b460p-53'), pi)
        self.identical(fromHex('0xc90fdaa22168c0p-54'), pi)
        self.identical(fromHex('0x1921fb54442d180p-55'), pi)


        # results that should overflow...
        self.assertRaises(OverflowError, fromHex, '-0x1p1024')
        self.assertRaises(OverflowError, fromHex, '0x1p+1025')
        self.assertRaises(OverflowError, fromHex, '+0X1p1030')
        self.assertRaises(OverflowError, fromHex, '-0x1p+1100')
        self.assertRaises(OverflowError, fromHex, '0X1p123456789123456789')
        self.assertRaises(OverflowError, fromHex, '+0X.8p+1025')
        self.assertRaises(OverflowError, fromHex, '+0x0.8p1025')
        self.assertRaises(OverflowError, fromHex, '-0x0.4p1026')
        self.assertRaises(OverflowError, fromHex, '0X2p+1023')
        self.assertRaises(OverflowError, fromHex, '0x2.p1023')
        self.assertRaises(OverflowError, fromHex, '-0x2.0p+1023')
        self.assertRaises(OverflowError, fromHex, '+0X4p+1022')
        self.assertRaises(OverflowError, fromHex, '0x1.ffffffffffffffp+1023')
        self.assertRaises(OverflowError, fromHex, '-0X1.fffffffffffff9p1023')
        self.assertRaises(OverflowError, fromHex, '0X1.fffffffffffff8p1023')
        self.assertRaises(OverflowError, fromHex, '+0x3.fffffffffffffp1022')
        self.assertRaises(OverflowError, fromHex, '0x3fffffffffffffp+970')
        self.assertRaises(OverflowError, fromHex, '0x10000000000000000p960')
        self.assertRaises(OverflowError, fromHex, '-0Xffffffffffffffffp960')

        # ...and those that round to +-max float
        self.identical(fromHex('+0x1.fffffffffffffp+1023'), MAX)
        self.identical(fromHex('-0X1.fffffffffffff7p1023'), -MAX)
        self.identical(fromHex('0X1.fffffffffffff7fffffffffffffp1023'), MAX)

        # zeros
        self.identical(fromHex('0x0p0'), 0.0)
        self.identical(fromHex('0x0p1000'), 0.0)
        self.identical(fromHex('-0x0p1023'), -0.0)
        self.identical(fromHex('0X0p1024'), 0.0)
        self.identical(fromHex('-0x0p1025'), -0.0)
        self.identical(fromHex('0X0p2000'), 0.0)
        self.identical(fromHex('0x0p123456789123456789'), 0.0)
        self.identical(fromHex('-0X0p-0'), -0.0)
        self.identical(fromHex('-0X0p-1000'), -0.0)
        self.identical(fromHex('0x0p-1023'), 0.0)
        self.identical(fromHex('-0X0p-1024'), -0.0)
        self.identical(fromHex('-0x0p-1025'), -0.0)
        self.identical(fromHex('-0x0p-1072'), -0.0)
        self.identical(fromHex('0X0p-1073'), 0.0)
        self.identical(fromHex('-0x0p-1074'), -0.0)
        self.identical(fromHex('0x0p-1075'), 0.0)
        self.identical(fromHex('0X0p-1076'), 0.0)
        self.identical(fromHex('-0X0p-2000'), -0.0)
        self.identical(fromHex('-0x0p-123456789123456789'), -0.0)

        # values that should underflow to 0
        self.identical(fromHex('0X1p-1075'), 0.0)
        self.identical(fromHex('-0X1p-1075'), -0.0)
        self.identical(fromHex('-0x1p-123456789123456789'), -0.0)
        self.identical(fromHex('0x1.00000000000000001p-1075'), TINY)
        self.identical(fromHex('-0x1.1p-1075'), -TINY)
        self.identical(fromHex('0x1.fffffffffffffffffp-1075'), TINY)

        # check round-half-even is working correctly near 0 ...
        self.identical(fromHex('0x1p-1076'), 0.0)
        self.identical(fromHex('0X2p-1076'), 0.0)
        self.identical(fromHex('0X3p-1076'), TINY)
        self.identical(fromHex('0x4p-1076'), TINY)
        self.identical(fromHex('0X5p-1076'), TINY)
        self.identical(fromHex('0X6p-1076'), 2*TINY)
        self.identical(fromHex('0x7p-1076'), 2*TINY)
        self.identical(fromHex('0X8p-1076'), 2*TINY)
        self.identical(fromHex('0X9p-1076'), 2*TINY)
        self.identical(fromHex('0xap-1076'), 2*TINY)
        self.identical(fromHex('0Xbp-1076'), 3*TINY)
        self.identical(fromHex('0xcp-1076'), 3*TINY)
        self.identical(fromHex('0Xdp-1076'), 3*TINY)
        self.identical(fromHex('0Xep-1076'), 4*TINY)
        self.identical(fromHex('0xfp-1076'), 4*TINY)
        self.identical(fromHex('0x10p-1076'), 4*TINY)
        self.identical(fromHex('-0x1p-1076'), -0.0)
        self.identical(fromHex('-0X2p-1076'), -0.0)
        self.identical(fromHex('-0x3p-1076'), -TINY)
        self.identical(fromHex('-0X4p-1076'), -TINY)
        self.identical(fromHex('-0x5p-1076'), -TINY)
        self.identical(fromHex('-0x6p-1076'), -2*TINY)
        self.identical(fromHex('-0X7p-1076'), -2*TINY)
        self.identical(fromHex('-0X8p-1076'), -2*TINY)
        self.identical(fromHex('-0X9p-1076'), -2*TINY)
        self.identical(fromHex('-0Xap-1076'), -2*TINY)
        self.identical(fromHex('-0xbp-1076'), -3*TINY)
        self.identical(fromHex('-0xcp-1076'), -3*TINY)
        self.identical(fromHex('-0Xdp-1076'), -3*TINY)
        self.identical(fromHex('-0xep-1076'), -4*TINY)
        self.identical(fromHex('-0Xfp-1076'), -4*TINY)
        self.identical(fromHex('-0X10p-1076'), -4*TINY)

        # ... and near MIN ...
        self.identical(fromHex('0x0.ffffffffffffd6p-1022'), MIN-3*TINY)
        self.identical(fromHex('0x0.ffffffffffffd8p-1022'), MIN-2*TINY)
        self.identical(fromHex('0x0.ffffffffffffdap-1022'), MIN-2*TINY)
        self.identical(fromHex('0x0.ffffffffffffdcp-1022'), MIN-2*TINY)
        self.identical(fromHex('0x0.ffffffffffffdep-1022'), MIN-2*TINY)
        self.identical(fromHex('0x0.ffffffffffffe0p-1022'), MIN-2*TINY)
        self.identical(fromHex('0x0.ffffffffffffe2p-1022'), MIN-2*TINY)
        self.identical(fromHex('0x0.ffffffffffffe4p-1022'), MIN-2*TINY)
        self.identical(fromHex('0x0.ffffffffffffe6p-1022'), MIN-2*TINY)
        self.identical(fromHex('0x0.ffffffffffffe8p-1022'), MIN-2*TINY)
        self.identical(fromHex('0x0.ffffffffffffeap-1022'), MIN-TINY)
        self.identical(fromHex('0x0.ffffffffffffecp-1022'), MIN-TINY)
        self.identical(fromHex('0x0.ffffffffffffeep-1022'), MIN-TINY)
        self.identical(fromHex('0x0.fffffffffffff0p-1022'), MIN-TINY)
        self.identical(fromHex('0x0.fffffffffffff2p-1022'), MIN-TINY)
        self.identical(fromHex('0x0.fffffffffffff4p-1022'), MIN-TINY)
        self.identical(fromHex('0x0.fffffffffffff6p-1022'), MIN-TINY)
        self.identical(fromHex('0x0.fffffffffffff8p-1022'), MIN)
        self.identical(fromHex('0x0.fffffffffffffap-1022'), MIN)
        self.identical(fromHex('0x0.fffffffffffffcp-1022'), MIN)
        self.identical(fromHex('0x0.fffffffffffffep-1022'), MIN)
        self.identical(fromHex('0x1.00000000000000p-1022'), MIN)
        self.identical(fromHex('0x1.00000000000002p-1022'), MIN)
        self.identical(fromHex('0x1.00000000000004p-1022'), MIN)
        self.identical(fromHex('0x1.00000000000006p-1022'), MIN)
        self.identical(fromHex('0x1.00000000000008p-1022'), MIN)
        self.identical(fromHex('0x1.0000000000000ap-1022'), MIN+TINY)
        self.identical(fromHex('0x1.0000000000000cp-1022'), MIN+TINY)
        self.identical(fromHex('0x1.0000000000000ep-1022'), MIN+TINY)
        self.identical(fromHex('0x1.00000000000010p-1022'), MIN+TINY)
        self.identical(fromHex('0x1.00000000000012p-1022'), MIN+TINY)
        self.identical(fromHex('0x1.00000000000014p-1022'), MIN+TINY)
        self.identical(fromHex('0x1.00000000000016p-1022'), MIN+TINY)
        self.identical(fromHex('0x1.00000000000018p-1022'), MIN+2*TINY)

        # ... and near 1.0.
        self.identical(fromHex('0x0.fffffffffffff0p0'), 1.0-EPS)
        self.identical(fromHex('0x0.fffffffffffff1p0'), 1.0-EPS)
        self.identical(fromHex('0X0.fffffffffffff2p0'), 1.0-EPS)
        self.identical(fromHex('0x0.fffffffffffff3p0'), 1.0-EPS)
        self.identical(fromHex('0X0.fffffffffffff4p0'), 1.0-EPS)
        self.identical(fromHex('0X0.fffffffffffff5p0'), 1.0-EPS/2)
        self.identical(fromHex('0X0.fffffffffffff6p0'), 1.0-EPS/2)
        self.identical(fromHex('0x0.fffffffffffff7p0'), 1.0-EPS/2)
        self.identical(fromHex('0x0.fffffffffffff8p0'), 1.0-EPS/2)
        self.identical(fromHex('0X0.fffffffffffff9p0'), 1.0-EPS/2)
        self.identical(fromHex('0X0.fffffffffffffap0'), 1.0-EPS/2)
        self.identical(fromHex('0x0.fffffffffffffbp0'), 1.0-EPS/2)
        self.identical(fromHex('0X0.fffffffffffffcp0'), 1.0)
        self.identical(fromHex('0x0.fffffffffffffdp0'), 1.0)
        self.identical(fromHex('0X0.fffffffffffffep0'), 1.0)
        self.identical(fromHex('0x0.ffffffffffffffp0'), 1.0)
        self.identical(fromHex('0X1.00000000000000p0'), 1.0)
        self.identical(fromHex('0X1.00000000000001p0'), 1.0)
        self.identical(fromHex('0x1.00000000000002p0'), 1.0)
        self.identical(fromHex('0X1.00000000000003p0'), 1.0)
        self.identical(fromHex('0x1.00000000000004p0'), 1.0)
        self.identical(fromHex('0X1.00000000000005p0'), 1.0)
        self.identical(fromHex('0X1.00000000000006p0'), 1.0)
        self.identical(fromHex('0X1.00000000000007p0'), 1.0)
        self.identical(fromHex('0x1.00000000000007ffffffffffffffffffffp0'),
                       1.0)
        self.identical(fromHex('0x1.00000000000008p0'), 1.0)
        self.identical(fromHex('0x1.00000000000008000000000000000001p0'),
                       1+EPS)
        self.identical(fromHex('0X1.00000000000009p0'), 1.0+EPS)
        self.identical(fromHex('0x1.0000000000000ap0'), 1.0+EPS)
        self.identical(fromHex('0x1.0000000000000bp0'), 1.0+EPS)
        self.identical(fromHex('0X1.0000000000000cp0'), 1.0+EPS)
        self.identical(fromHex('0x1.0000000000000dp0'), 1.0+EPS)
        self.identical(fromHex('0x1.0000000000000ep0'), 1.0+EPS)
        self.identical(fromHex('0X1.0000000000000fp0'), 1.0+EPS)
        self.identical(fromHex('0x1.00000000000010p0'), 1.0+EPS)
        self.identical(fromHex('0X1.00000000000011p0'), 1.0+EPS)
        self.identical(fromHex('0x1.00000000000012p0'), 1.0+EPS)
        self.identical(fromHex('0X1.00000000000013p0'), 1.0+EPS)
        self.identical(fromHex('0X1.00000000000014p0'), 1.0+EPS)
        self.identical(fromHex('0x1.00000000000015p0'), 1.0+EPS)
        self.identical(fromHex('0x1.00000000000016p0'), 1.0+EPS)
        self.identical(fromHex('0X1.00000000000017p0'), 1.0+EPS)
        self.identical(fromHex('0x1.00000000000017ffffffffffffffffffffp0'),
                       1.0+EPS)
        self.identical(fromHex('0x1.00000000000018p0'), 1.0+2*EPS)
        self.identical(fromHex('0X1.00000000000018000000000000000001p0'),
                       1.0+2*EPS)
        self.identical(fromHex('0x1.00000000000019p0'), 1.0+2*EPS)
        self.identical(fromHex('0X1.0000000000001ap0'), 1.0+2*EPS)
        self.identical(fromHex('0X1.0000000000001bp0'), 1.0+2*EPS)
        self.identical(fromHex('0x1.0000000000001cp0'), 1.0+2*EPS)
        self.identical(fromHex('0x1.0000000000001dp0'), 1.0+2*EPS)
        self.identical(fromHex('0x1.0000000000001ep0'), 1.0+2*EPS)
        self.identical(fromHex('0X1.0000000000001fp0'), 1.0+2*EPS)
        self.identical(fromHex('0x1.00000000000020p0'), 1.0+2*EPS)

    def test_roundtrip(self):
        def roundtrip(x):
            return fromHex(toHex(x))

        for x in [NAN, INF, self.MAX, self.MIN, self.MIN-self.TINY, self.TINY, 0.0]:
            self.identical(x, roundtrip(x))
            self.identical(-x, roundtrip(-x))

        # fromHex(toHex(x)) should exactly recover x, for any non-NaN float x.
        import random
        for i in range(10000):
            e = random.randrange(1200)
            m = random.random()
            try:
                x = ldexp(m, e)
            except OverflowError:
                pass
            else:
                self.identical(x, fromHex(toHex(x)))

            try:
                x = -1*ldexp(m, e)
            except OverflowError:
                pass
            else:
                self.identical(x, fromHex(toHex(x)))

    def test_subclass(self):
        class F(float):
            def __new__(cls, value):
                return float.__new__(cls, value + 1)

        f = F.fromhex((1.5).hex())
        self.assertEqual(type(f), F)
        self.assertEqual(f, 2.5)

        class F2(float):
            def __init__(self, value):
                self.foo = 'bar'

        f = F2.fromhex((1.5).hex())
        self.assertEqual(type(f), F2)
        self.assertEqual(f, 1.5)
        self.assertEqual(getattr(f, 'foo', 'none'), 'bar')

    def test_GR8901(self):
        class F(float):
            def _new_(cls, value):
                return float._new_(cls, value + 1)

            @classmethod
            def fromhex(cls, value1, value2):
                return super(F, cls).fromhex(value1 + value2)

        f = F.fromhex('1', '1')
        self.assertEqual(17.0, f)
        self.assertEqual(F, type(f))

class MyFloat(float):
    pass

class RealImagConjugateTests(unittest.TestCase):

    def test_real_imag(self):
        def builtinTest(number):
            a = float(number)
            b = a.real
            c = a.imag
            assert a == b
            assert a is b
            assert c == 0
            assert type(a) == float
            assert type(b) == float
            assert type(c) == float

        builtinTest(-9.1)
        builtinTest(0.0)
        builtinTest(9.2)
        builtinTest(6227020800.90)
        builtinTest(9999992432902008176640000999999.1)

    def test_real_imag_subclass(self):
        def subclassTest(number):
            a = MyFloat(number)
            b = a.real
            c = a.imag
            assert a == b
            assert a is not b
            assert c == 0.0
            assert type(a) == MyFloat
            assert type(b) == float
            assert type(c) == float

        subclassTest(-9.0)
        subclassTest(0.0)
        subclassTest(9.1)
        subclassTest(6227020800.2)
        subclassTest(9999992432902008176640000999999.33)

    def test_conjugate(self):
        def builtinTest(number):
            a = float(number)
            b = a.conjugate()
            assert a == b
            assert a is b
            assert type(a) == float
            assert type(b) == float

        builtinTest(-9.1)
        builtinTest(0.0)
        builtinTest(9.2)
        builtinTest(6227020800.90)
        builtinTest(9999992432902008176640000999999.1)

    def test_conjugate_subclass(self):
        def subclassTest(number):
            a = MyFloat(number)
            b = a.conjugate()
            assert a == b
            assert a is not b
            assert type(a) == MyFloat
            assert type(b) == float

        subclassTest(-9.0)
        subclassTest(0.0)
        subclassTest(9.1)
        subclassTest(6227020800.2)
        subclassTest(9999992432902008176640000999999.33)

    def test_trunc(self):
        self.assertEqual(float(1).__trunc__(), 1)
        self.assertEqual(float(1.99).__trunc__(), 1)
        self.assertEqual(float(-1.99).__trunc__(), -1)

        self.assertRaises(ValueError, float('nan').__trunc__)
        self.assertRaises(OverflowError, float('inf').__trunc__)
        self.assertRaises(OverflowError, float('-inf').__trunc__)

        self.assertEqual(MyFloat(1).__trunc__(), 1)
        self.assertEqual(MyFloat(1.99).__trunc__(), 1)
        self.assertEqual(MyFloat(-1.99).__trunc__(), -1)

        self.assertRaises(ValueError, MyFloat('nan').__trunc__)
        self.assertRaises(OverflowError, MyFloat('inf').__trunc__)
        self.assertRaises(OverflowError, MyFloat('-inf').__trunc__)

#locate file with float format test values
test_dir = os.path.dirname(__file__) or os.curdir
format_testfile = os.path.join(test_dir, 'formatfloat_testcases.txt')

class FormatTests(unittest.TestCase):

    def test_format(self):
        # these should be rewritten to use both format(x, spec) and
        # x.__format__(spec)

        self.assertEqual(format(0.0, 'f'), '0.000000')

        # the default is 'g', except for empty format spec
        self.assertEqual(format(0.0, ''), '0.0')
        self.assertEqual(format(0.01, ''), '0.01')
        self.assertEqual(format(0.01, 'g'), '0.01')

        # empty presentation type should format in the same way as str
        # (issue 5920)
        x = 100/7.

        self.assertEqual(format(x, ''), str(x))
        self.assertEqual(format(x, '-'), str(x))
        self.assertEqual(format(x, '>'), str(x))
        self.assertEqual(format(x, '2'), str(x))

        self.assertEqual(format(1.0, 'f'), '1.000000')

        self.assertEqual(format(-1.0, 'f'), '-1.000000')

        self.assertEqual(format( 1.0, ' f'), ' 1.000000')
        self.assertEqual(format(-1.0, ' f'), '-1.000000')
        self.assertEqual(format( 1.0, '+f'), '+1.000000')
        self.assertEqual(format(-1.0, '+f'), '-1.000000')

        # % formatting
        self.assertEqual(format(-1.0, '%'), '-100.000000%')

        # conversion to string should fail
        self.assertRaises(ValueError, format, 3.0, "s")

        # other format specifiers shouldn't work on floats,
        #  in particular int specifiers
        for format_spec in ([chr(x) for x in range(ord('a'), ord('z')+1)] +
                            [chr(x) for x in range(ord('A'), ord('Z')+1)]):

            if not format_spec in 'eEfFgGn%rNz':
                self.assertRaises(ValueError, format, 0.0, format_spec)
                self.assertRaises(ValueError, format, 1.0, format_spec)
                self.assertRaises(ValueError, format, -1.0, format_spec)
                self.assertRaises(ValueError, format, 1e100, format_spec)
                self.assertRaises(ValueError, format, -1e100, format_spec)
                self.assertRaises(ValueError, format, 1e-100, format_spec)
                self.assertRaises(ValueError, format, -1e-100, format_spec)

        # issue 3382
        self.assertEqual(format(NAN, 'f'), 'nan')
        self.assertEqual(format(NAN, 'F'), 'NAN')
        self.assertEqual(format(INF, 'f'), 'inf')
        self.assertEqual(format(INF, 'F'), 'INF')
        self.assertEqual(format(INF, '07,f'), '0000inf')
        self.assertEqual(format(NAN, '07,f'), '0000nan')
        self.assertEqual(format(-INF, '07_f'), '-000inf')

    def test_negative_zero_format(self):
        self.assertEqual(format(0.0, 'zf'), '0.000000')
        self.assertEqual(format(-0.0, 'z.1f'), '0.0')
        self.assertEqual(format(-0.01, 'z.1f'), '0.0')
        self.assertEqual(format(-0.09, 'z.1f'), '-0.1')
        self.assertEqual(format(-0.001, 'z.2e'), '-1.00e-03')
        self.assertEqual(format(-0.001, 'z.2g'), '-0.001')
        self.assertEqual(format(-0.001, 'z.2%'), '-0.10%')

        self.assertEqual(format(-0.0, ' z.0f'), ' 0')
        self.assertEqual(format(-0.0, '+z.0f'), '+0')
        self.assertEqual(format(-0.0, '-z.0f'), '0')
        self.assertEqual(format(-0.0, 'z>6.1f'), 'zz-0.0')
        self.assertEqual(format(-0.0, 'z>z6.1f'), 'zzz0.0')

        self.assertEqual(format(-0, 'z.1f'), '0.0')
        self.assertEqual(format(complex(0.0, -0.01), 'z.1f'), '0.0+0.0j')
        self.assertEqual(format(complex(-0.0, -0.0), 'z'), '(0+0j)')

        with self.assertRaisesRegex(ValueError, 'Negative zero coercion'):
            format(0, 'zd')
        with self.assertRaisesRegex(ValueError, 'Negative zero coercion'):
            format('x', 'zs')
        with self.assertRaises(ValueError):
            format(0.0, 'z+f')
        with self.assertRaises(ValueError):
            format(0.0, 'fz')

    def test_format_testfile(self):
        with open(format_testfile) as testfile:
            for line in testfile:
                if line.startswith('--'):
                    continue
                line = line.strip()
                if not line:
                    continue

                lhs, rhs = map(str.strip, line.split('->'))
                fmt, arg = lhs.split()
                self.assertEqual(fmt % float(arg), rhs)
                self.assertEqual(fmt % -float(arg), '-' + rhs)

    def test_issue5864(self):
        self.assertEqual(format(123.456, '.4'), '123.5')
        self.assertEqual(format(1234.56, '.4'), '1.235e+03')
        self.assertEqual(format(12345.6, '.4'), '1.235e+04')

class ReprTests(unittest.TestCase):
    def test_repr(self):
        floats_file = open(os.path.join(os.path.split(__file__)[0],
                           'floating_points.txt'))
        for line in floats_file:
            line = line.strip()
            if not line or line.startswith('#'):
                continue
            v = eval(line)
            self.assertEqual(v, eval(repr(v)))
        floats_file.close()

    def test_repr_subnormal_one_digit(self):
        self.assertEqual(repr(5e-324), '5e-324')
        self.assertEqual(repr(1e-323), '1e-323')
        self.assertEqual(repr(1.5e-323), '1.5e-323')
        self.assertEqual(repr(5e-323), '5e-323')
        self.assertEqual(repr(-5e-324), '-5e-324')
        self.assertEqual(repr(2.2250738585072014e-308), '2.2250738585072014e-308')

    @unittest.skipUnless(getattr(sys, 'float_repr_style', '') == 'short',
                         "applies only when using short float repr style")
    def test_short_repr(self):
        # test short float repr introduced in Python 3.1.  One aspect
        # of this repr is that we get some degree of str -> float ->
        # str roundtripping.  In particular, for any numeric string
        # containing 15 or fewer significant digits, those exact same
        # digits (modulo trailing zeros) should appear in the output.
        # No more repr(0.03) -> "0.029999999999999999"!

        test_strings = [
            # output always includes *either* a decimal point and at
            # least one digit after that point, or an exponent.
            '0.0',
            '1.0',
            '0.01',
            '0.02',
            '0.03',
            '0.04',
            '0.05',
            '1.23456789',
            '10.0',
            '100.0',
            # values >= 1e16 get an exponent...
            '1000000000000000.0',
            '9999999999999990.0',
            '1e+16',
            '1e+17',
            # ... and so do values < 1e-4
            '0.001',
            '0.001001',
            '0.00010000000000001',
            '0.0001',
            '9.999999999999e-05',
            '1e-05',
            # values designed to provoke failure if the FPU rounding
            # precision isn't set correctly
            '8.72293771110361e+25',
            '7.47005307342313e+26',
            '2.86438000439698e+28',
            '8.89142905246179e+28',
            '3.08578087079232e+35',
            ]

        for s in test_strings:
            negs = '-'+s
            self.assertEqual(s, repr(float(s)))
            self.assertEqual(negs, repr(float(negs)))
            # Since Python 3.2, repr and str are identical
            self.assertEqual(repr(float(s)), str(float(s)))
            self.assertEqual(repr(float(negs)), str(float(negs)))


class SubclassTests(unittest.TestCase):
    def test_subclass_nan(self):
        self.assertEqual(MyFloat, type(MyFloat('nan')))
