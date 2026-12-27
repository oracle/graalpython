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
import socket
import sys
import unittest

import _socket


def _native_posix_socket_backend():
    if sys.platform == "win32":
        return False
    try:
        return __graalpython__.posix_module_backend() == "native"
    except NameError:
        return sys.implementation.name != "graalpy"


@unittest.skipUnless(_native_posix_socket_backend(), "requires native POSIX _socket.socketpair")
class TestSocketpair(unittest.TestCase):
    def test_hasattr_socketpair(self):
        self.assertTrue(hasattr(_socket, "socketpair"))

    def test_socket_socketpair_default_af_unix(self):
        s1, s2 = socket.socketpair()
        self.addCleanup(s1.close)
        self.addCleanup(s2.close)
        self.assertEqual(s1.family, socket.AF_UNIX)
        self.assertEqual(s2.family, socket.AF_UNIX)

    def test_socket_socketpair_explicit_af_unix(self):
        s1, s2 = socket.socketpair(socket.AF_UNIX, socket.SOCK_STREAM)
        self.addCleanup(s1.close)
        self.addCleanup(s2.close)
        self.assertEqual(s1.family, socket.AF_UNIX)
        self.assertEqual(s2.type, socket.SOCK_STREAM)

    def test_socketpair_send_recv(self):
        s1, s2 = socket.socketpair()
        self.addCleanup(s1.close)
        self.addCleanup(s2.close)
        s1.sendall(b"graalpy-socketpair")
        self.assertEqual(s2.recv(64), b"graalpy-socketpair")
        s2.sendall(b"ack")
        self.assertEqual(s1.recv(3), b"ack")

    def test_socket_module_socketpair(self):
        a, b = _socket.socketpair(socket.AF_UNIX, socket.SOCK_STREAM, 0)
        self.addCleanup(a.close)
        self.addCleanup(b.close)
        self.assertIsInstance(a, _socket.socket)
        self.assertEqual(a.family, socket.AF_UNIX)


def test_socketpair_module_default_af_unix():
    if not _native_posix_socket_backend():
        return
    s1, s2 = socket.socketpair()
    try:
        assert s1.family == socket.AF_UNIX
        assert hasattr(_socket, "socketpair")
    finally:
        s1.close()
        s2.close()