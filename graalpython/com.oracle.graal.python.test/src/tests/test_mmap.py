# Copyright (c) 2024, 2026, Oracle and/or its affiliates. All rights reserved.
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

import errno
import mmap
import os
import sys
import tempfile
import time
import unittest

PAGESIZE = mmap.PAGESIZE
FIND_BUFFER_SIZE = 1024  # keep in sync with FindNode#BUFFER_SIZE
NAMED_MMAP_SUPPORTED = (
    sys.platform == "win32"
    and (sys.implementation.name != "graalpy" or __graalpython__.posix_module_backend() == "native")
)


@unittest.skipUnless(NAMED_MMAP_SUPPORTED, "requires native Windows named mmap support")
def test_named_mmap_clears_windows_last_error():
    import ctypes
    import _winapi

    # A use_last_error ctypes call must not make _winapi.GetLastError return the stale private
    # ctypes copy after mmap has cleared the actual OS thread state.
    ctypes.set_last_error(_winapi.ERROR_ALREADY_EXISTS)
    try:
        tagname = f"graalpy-mmap-test-{os.getpid()}-{time.time_ns()}"
        m = mmap.mmap(-1, 1, tagname=tagname)
        try:
            assert _winapi.GetLastError() == 0
        finally:
            m.close()
    finally:
        ctypes.set_last_error(0)


@unittest.skipUnless(NAMED_MMAP_SUPPORTED, "requires native Windows named mmap support")
def test_windows_tagname_as_third_positional_argument():
    data = b"named mmap"
    tagname = f"graalpy-mmap-test-{os.getpid()}-{time.time_ns()}"
    m1 = mmap.mmap(-1, len(data), tagname)
    try:
        m1[:] = data
        m2 = mmap.mmap(-1, len(data), tagname=tagname)
        try:
            assert m2[:] == data
        finally:
            m2.close()
    finally:
        m1.close()


def test_map_private_constant_matches_platform():
    assert hasattr(mmap, "MAP_PRIVATE") == (sys.platform != "win32")


def test_access_copy_without_map_private_constant():
    m = mmap.mmap(-1, 1, access=mmap.ACCESS_COPY)
    try:
        m[0] = b'a'[0]
        assert m[:] == b'a'
    finally:
        m.close()


@unittest.skipIf(sys.platform == "win32", "trackfd is Unix-only")
def test_trackfd():
    test_case = unittest.TestCase()
    # The emulated POSIX backend reopens the file by path when creating the mapping.
    # TemporaryFile unlinks that path immediately on POSIX (GR-29159).
    with tempfile.NamedTemporaryFile() as f:
        f.write(b"x" * 64)
        f.flush()
        with mmap.mmap(f.fileno(), 32) as m:
            assert m.size() == 64
        with mmap.mmap(f.fileno(), 32, trackfd=False) as m:
            f.close()
            assert len(m) == 32
            with test_case.assertRaises(OSError) as error:
                m.size()
            assert error.exception.errno == errno.EBADF
            with test_case.assertRaisesRegex(ValueError, "trackfd=False"):
                m.resize(16)
            assert m[:1] == b"x"


def test_find():
    cases = [
        # (size, needle_pos)
        (FIND_BUFFER_SIZE * 3 + 1, FIND_BUFFER_SIZE * 3 - 2),
        (FIND_BUFFER_SIZE * 3 + 3, FIND_BUFFER_SIZE * 3),
        (FIND_BUFFER_SIZE * 2, FIND_BUFFER_SIZE),
        (FIND_BUFFER_SIZE * 2, FIND_BUFFER_SIZE - 1),
        (11, 1),
    ]
    for (size, needle_pos) in cases:
        m = mmap.mmap(-1, size)
        m[needle_pos] = b'a'[0]
        m[needle_pos + 1] = b'b'[0]
        m[needle_pos + 2] = b'c'[0]
        assert m.find(b'abc') == needle_pos
        assert m.find(b'abc', 0, needle_pos) == -1
        assert m.find(b'abc', 0, needle_pos + 2) == -1
        assert m.find(b'abc', 0, needle_pos + 3) == needle_pos
        assert m.find(b'abc', needle_pos) == needle_pos
        assert m.find(b'abc', needle_pos + 1) == -1
        assert m.find(b'abc', needle_pos - 1) == needle_pos
        m.close()


def test_getitem():
    m = mmap.mmap(-1, 12)
    for i in range(0, 12):
        m[i] = i
    assert m[slice(-10, 100)] == b'\x02\x03\x04\x05\x06\x07\x08\t\n\x0b'

    assert m[-len(m)] == 0
    assert m.__getitem__(-len(m)) == 0
    for i in range(-len(m) - 1, -2 * len(m) - 1, -1):
        try:
            m[i]
        except IndexError:
            pass
        else:
            assert False, "expected IndexError"
        try:
            m.__getitem__(i)
        except IndexError:
            pass
        else:
            assert False, "expected IndexError"


def test_getitem_extended_slice():
    data = bytes(range(10))
    with mmap.mmap(-1, len(data)) as m:
        m[:] = data
        for start in (None, 0, 1, 7, 20, -1, -3, -20):
            for stop in (None, 0, 1, 7, 20, -1, -3, -20):
                for step in (None, 1, 2, 3, 20, -1, -2, -3, -20):
                    assert m[start:stop:step] == data[start:stop:step], (start, stop, step)


def test_setitem_negative_index_boundary():
    m = mmap.mmap(-1, 5)
    m[:] = b'abcde'
    m[-len(m)] = ord('A')
    m.__setitem__(-1, ord('E'))
    assert m[:] == b'AbcdE'
    for i in range(-len(m) - 1, -2 * len(m) - 1, -1):
        try:
            m[i] = ord('x')
        except IndexError:
            pass
        else:
            assert False, "expected IndexError"
        try:
            m.__setitem__(i, ord('x'))
        except IndexError:
            pass
        else:
            assert False, "expected IndexError"
    assert m[:] == b'AbcdE'


def test_delitem_negative_index_boundary():
    m = mmap.mmap(-1, 5)
    m[:] = b'abcde'
    try:
        del m[-len(m)]
    except TypeError:
        pass
    else:
        assert False, "expected TypeError"
    try:
        m.__delitem__(-1)
    except TypeError:
        pass
    else:
        assert False, "expected TypeError"

    for i in range(-len(m) - 1, -2 * len(m) - 1, -1):
        try:
            del m[i]
        except TypeError:
            pass
        else:
            assert False, "expected TypeError"
        try:
            m.__delitem__(i)
        except TypeError:
            pass
        else:
            assert False, "expected TypeError"
    assert m[:] == b'abcde'


def test_setitem_validation_order():
    test_case = unittest.TestCase()
    with mmap.mmap(-1, 5) as m:
        for index in (-6, 5):
            with test_case.assertRaises(TypeError):
                m[index] = b'x'
            with test_case.assertRaises(ValueError):
                m[index] = 256
            with test_case.assertRaises(IndexError):
                m[index] = ord('x')


def test_setitem_close_reentrancy():
    test_case = unittest.TestCase()

    class CloseOnIndex:
        def __index__(self):
            m.close()
            return 0

    for source in ('index', 'value', 'slice'):
        with mmap.mmap(-1, 5) as m:
            with test_case.assertRaises(ValueError):
                if source == 'index':
                    m[CloseOnIndex()] = 0
                elif source == 'value':
                    m[0] = CloseOnIndex()
                else:
                    m[slice(CloseOnIndex(), 1)] = b'x'
            assert m.closed


def test_readline():
    m = mmap.mmap(-1, 9)
    for i in range(0, 9):
        m[i] = i
    m[4] = b'\n'[0]
    assert m.readline() == b'\x00\x01\x02\x03\n'
    assert m.readline() == b'\x05\x06\x07\x08'

    m = mmap.mmap(-1, 1024 + 3)
    m[1024] = b'\n'[0]
    m[1025] = b'a'[0]
    m[1026] = b'b'[0]
    assert m.readline() == (b'\x00' * 1024) + b'\n'
    assert m.readline() == b'ab'


@unittest.skipUnless(
    sys.implementation.name == "graalpy" and __graalpython__.posix_module_backend() == "java",
    "requires the Java POSIX backend",
)
def test_readline_truncated_file():
    with tempfile.TemporaryDirectory() as tmpdir:
        path = os.path.join(tmpdir, "truncated")
        with open(path, "w+b") as f:
            f.write(b"abcdef")
            f.flush()
            with mmap.mmap(f.fileno(), 6, access=mmap.ACCESS_READ) as m:
                f.truncate(3)
                assert m.readline() == b"abc"
                assert m.tell() == 3
                f.truncate(0)
                m.seek(0)
                assert m.readline() == b""
                assert m.tell() == 0


def test_iter():
    m = mmap.mmap(-1, 3)
    for i in range(0, 3):
        m[i] = i + 2

    it = iter(m)
    assert next(it) == b'\x02'
    assert next(it) == b'\x03'
    assert next(it) == b'\x04'

    l = list()
    for i in m:
        l.append(i)

    assert l == [b'\x02', b'\x03', b'\x04']


def test_move():
    m = mmap.mmap(-1, 6)
    m[:] = b"abcdef"
    assert m.move(1, 0, 4) is None
    assert m[:] == b"aabcdf"
    m[:] = b"abcdef"
    m.move(0, 2, 4)
    assert m[:] == b"cdefef"
    m.move(3, 3, 3)
    m.move(6, 0, 0)
    assert m[:] == b"cdefef"
    for args in [(-1, 0, 1), (0, -1, 1), (0, 0, -1), (0, 3, 4), (3, 0, 4), (7, 0, 0)]:
        try:
            m.move(*args)
        except ValueError:
            pass
        else:
            assert False, f"move{args} should raise ValueError"
    m.close()
    try:
        m.move(0, 0, 1)
    except ValueError:
        pass
    else:
        assert False, "move on a closed mmap should raise ValueError"


def test_move_large_overlapping():
    # larger than the copy buffer used by MoveNode, to exercise the chunked copy in both directions
    size = 64 * 1024 * 3 + 17
    data = bytes(i % 251 for i in range(size))
    for dest, src in [(1, 0), (0, 1), (1000, 3), (3, 1000)]:
        count = size - max(dest, src)
        m = mmap.mmap(-1, size)
        m[:] = data
        m.move(dest, src, count)
        assert m[:] == data[:dest] + data[src:src + count] + data[dest + count:]
        m.close()


def test_move_readonly():
    with tempfile.TemporaryDirectory() as tmpdir:
        path = os.path.join(tmpdir, "move_readonly")
        with open(path, "wb") as f:
            f.write(b"abcdef")
        with open(path, "rb") as f:
            with mmap.mmap(f.fileno(), 6, access=mmap.ACCESS_READ) as m:
                try:
                    m.move(1, 0, 4)
                except TypeError:
                    pass
                else:
                    assert False, "move on a readonly mmap should raise TypeError"
                assert m[:] == b"abcdef"


def test_move_positional_only():
    m = mmap.mmap(-1, 6)
    m[:] = b"abcdef"
    try:
        m.move(dest=1, src=0, count=4)
    except TypeError:
        pass
    else:
        assert False, "move should not accept keyword arguments"
    assert m[:] == b"abcdef"
    m.close()


def test_move_closed_checked_before_arguments():
    # CPython 3.13 checks the mapping before parsing the arguments (3.14+ converts them first)
    m = mmap.mmap(-1, 6)
    m.close()
    try:
        m.move(None, 0, 1)
    except ValueError:
        pass
    else:
        assert False, "move on a closed mmap should raise ValueError before converting the arguments"


def test_move_closed_by_index():
    m = mmap.mmap(-1, 6)

    class CloseOnIndex:
        def __index__(self):
            m.close()
            return 0

    try:
        m.move(CloseOnIndex(), 1, 1)
    except ValueError:
        pass
    else:
        assert False, "move should raise ValueError when __index__ closes the mmap"


@unittest.skipUnless(hasattr(mmap, "PROT_WRITE"), "requires mmap.PROT_WRITE")
def test_move_write_only_mapping():
    with tempfile.TemporaryDirectory() as tmpdir:
        path = os.path.join(tmpdir, "move_write_only")
        with open(path, "wb") as f:
            f.write(b"abcdef")
        with open(path, "r+b") as f:
            with mmap.mmap(f.fileno(), 6, prot=mmap.PROT_WRITE) as m:
                m.move(1, 0, 4)
                m.flush()
        with open(path, "rb") as f:
            assert f.read() == b"aabcdf"
