/*
 * Copyright (c) 2021, 2026, Oracle and/or its affiliates. All rights reserved.
 * DO NOT ALTER OR REMOVE COPYRIGHT NOTICES OR THIS FILE HEADER.
 *
 * The Universal Permissive License (UPL), Version 1.0
 *
 * Subject to the condition set forth below, permission is hereby granted to any
 * person obtaining a copy of this software, associated documentation and/or
 * data (collectively the "Software"), free of charge and under any and all
 * copyright rights in the Software, and any and all patent rights owned or
 * freely licensable by each licensor hereunder covering either (i) the
 * unmodified Software as contributed to or provided by such licensor, or (ii)
 * the Larger Works (as defined below), to deal in both
 *
 * (a) the Software, and
 *
 * (b) any piece of software and/or hardware listed in the lrgrwrks.txt file if
 * one is included with the Software each a "Larger Work" to which the Software
 * is contributed by such licensors),
 *
 * without restriction, including without limitation the rights to copy, create
 * derivative works of, display, perform, and distribute the Software and make,
 * use, sell, offer for sale, import, export, have made, and have sold the
 * Software and the Larger Work(s), and to sublicense the foregoing rights on
 * either these or other terms.
 *
 * This license is subject to the following condition:
 *
 * The above copyright notice and either this complete permission notice or at a
 * minimum a reference to the UPL must be included in all copies or substantial
 * portions of the Software.
 *
 * THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
 * IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
 * FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
 * AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
 * LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
 * OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
 * SOFTWARE.
 */
package com.oracle.graal.python.builtins.objects.socket;

import static com.oracle.graal.python.builtins.objects.exception.OSErrorEnum.EAGAIN;
import static com.oracle.graal.python.builtins.objects.exception.OSErrorEnum.EINTR;
import static com.oracle.graal.python.builtins.objects.exception.OSErrorEnum.EWOULDBLOCK;
import static com.oracle.graal.python.builtins.objects.socket.PSocket.INVALID_FD;
import static com.oracle.graal.python.nodes.BuiltinNames.T__SOCKET;
import static com.oracle.graal.python.util.PythonUtils.EMPTY_INT_ARRAY;

import com.oracle.graal.python.nodes.ErrorMessages;
import com.oracle.graal.python.nodes.PConstructAndRaiseNode;
import com.oracle.graal.python.runtime.GilNode;
import com.oracle.graal.python.runtime.PosixConstants;
import com.oracle.graal.python.runtime.PosixSupport;
import com.oracle.graal.python.runtime.PosixSupport.PosixErrnoException;
import com.oracle.graal.python.runtime.PosixSupport.PosixException;
import com.oracle.graal.python.runtime.PosixSupport.SelectResult;
import com.oracle.graal.python.runtime.PosixSupport.Timeval;
import com.oracle.graal.python.runtime.PythonContext;
import com.oracle.graal.python.runtime.object.PFactory;
import com.oracle.graal.python.util.TimeUtils;
import com.oracle.truffle.api.CompilerDirectives;
import com.oracle.truffle.api.frame.Frame;
import com.oracle.truffle.api.nodes.Node;
import com.oracle.truffle.api.object.Shape;

public class SocketUtils {
    @FunctionalInterface
    public interface SocketFunction<T> {
        T run(PosixSupport posixSupport) throws PosixException;
    }

    /**
     * Rough equivalent of CPython's {@code sock_call}. Takes care of calling select for connections
     * with timeouts and retrying the call on EINTR. Must be called with GIL held.
     */
    public static <T> T callSocketFunctionWithRetry(Frame frame, Node inliningTarget, PConstructAndRaiseNode.Lazy constructAndRaiseNode, PosixSupport posixSupport, GilNode gil,
                    PSocket socket, SocketFunction<T> function, boolean writing, boolean connect) throws PosixException {
        return callSocketFunctionWithRetry(frame, inliningTarget, constructAndRaiseNode, posixSupport, gil, socket, function, writing, connect, null);
    }

    /**
     * Rough equivalent of CPython's {@code sock_call_ex}. Takes care of calling select for
     * connections with timeouts and retrying the call on EINTR. Must be called with GIL held.
     */
    public static <T> T callSocketFunctionWithRetry(Frame frame, Node inliningTarget, PConstructAndRaiseNode.Lazy constructAndRaiseNode, PosixSupport posixSupport, GilNode gil,
                    PSocket socket, SocketFunction<T> function, boolean writing, boolean connect, TimeoutHelper timeoutHelperIn) throws PosixException {
        TimeoutHelper timeoutHelper = timeoutHelperIn;
        if (timeoutHelper == null && socket.getTimeoutNs() > 0) {
            timeoutHelper = new TimeoutHelper(socket.getTimeoutNs());
        }
        /*
         * outer loop to retry select() when select() is interrupted by a signal or to retry
         * select() and socket function on false positive
         */
        outer: while (true) {
            Timeval selectTimeout = null;
            if (timeoutHelper != null) {
                selectTimeout = timeoutHelper.checkAndGetRemainingTimeval(frame, inliningTarget, constructAndRaiseNode);
            }
            // For connect(), poll even for blocking socket. The connection runs asynchronously.
            if ((timeoutHelper != null || connect) && socket.getFd() != INVALID_FD) {
                try {
                    gil.release(true);
                    try {
                        boolean ready;
                        if (PosixConstants.IS_WIN32) {
                            int[] errorfds = connect ? new int[]{socket.getFd()} : EMPTY_INT_ARRAY;
                            if (writing) {
                                SelectResult selected = posixSupport.select(EMPTY_INT_ARRAY, new int[]{socket.getFd()}, errorfds, selectTimeout);
                                ready = selected.getWriteFds()[0] || connect && selected.getErrorFds()[0];
                            } else {
                                SelectResult selected = posixSupport.select(new int[]{socket.getFd()}, EMPTY_INT_ARRAY, errorfds, selectTimeout);
                                ready = selected.getReadFds()[0] || connect && selected.getErrorFds()[0];
                            }
                        } else {
                            int event = (writing ? PosixConstants.POLLOUT : PosixConstants.POLLIN).getValueIfDefined();
                            if (connect) {
                                event |= PosixConstants.POLLERR.getValueIfDefined();
                            }
                            int[] revents = new int[1];
                            posixSupport.poll(new int[]{socket.getFd()}, new int[]{event}, revents, pollTimeout(selectTimeout));
                            ready = revents[0] != 0;
                        }
                        if (!ready) {
                            throw constructAndRaiseNode.get(inliningTarget).raiseTimeoutError(frame, ErrorMessages.TIMED_OUT);
                        }
                    } finally {
                        gil.acquire();
                    }
                } catch (PosixErrnoException e) {
                    if (e.hasErrno(EINTR)) {
                        PythonContext.triggerAsyncActions(constructAndRaiseNode);
                        continue;
                    }
                    throw e;
                }
            }
            // inner loop to retry the socket function when interrupted by a signal
            while (true) {
                try {
                    gil.release(true);
                    try {
                        return function.run(posixSupport);
                    } finally {
                        gil.acquire();
                    }
                } catch (PosixErrnoException e) {
                    if (e.hasErrno(EINTR)) {
                        PythonContext.triggerAsyncActions(constructAndRaiseNode);
                        continue;
                    }
                    if (timeoutHelper != null && (e.hasErrno(EWOULDBLOCK) || e.hasErrno(EAGAIN))) {
                        /*
                         * False positive: sock_func() failed with EWOULDBLOCK or EAGAIN. For
                         * example, select() could indicate a socket is ready for reading, but the
                         * data then discarded by the OS because of a wrong checksum. Loop on
                         * select() to recheck for socket readiness.
                         */
                        continue outer;
                    }
                    throw e;
                }
            }
        }
    }

    private static int pollTimeout(Timeval timeout) {
        if (timeout == null) {
            return -1;
        }
        long milliseconds = timeout.getSeconds() * 1000 + (timeout.getMicroseconds() + 999) / 1000;
        return milliseconds > Integer.MAX_VALUE ? Integer.MAX_VALUE : (int) milliseconds;
    }

    public static void initializeSocket(PythonContext context, PSocket socket, int fd, int family, int type, int proto) throws PosixException {
        socket.setFd(fd);
        socket.setFamily(family);
        socket.setType(type);
        socket.setProto(proto);
        long defaultTimeout = context.lookupBuiltinModule(T__SOCKET).getModuleState(Long.class);
        socket.setTimeoutNs(defaultTimeout);
        if (defaultTimeout >= 0) {
            context.getPosixSupport().setBlocking(fd, false);
        }
    }

    public static PSocket createSocketFromFd(PythonContext context, Object socketType, Shape instanceShape, int fd, int family, int type, int proto) throws PosixException {
        PSocket socket = PFactory.createSocket(socketType, instanceShape);
        initializeSocket(context, socket, fd, family, type, proto);
        return socket;
    }

    public static void closeFdOnFailure(PythonContext context, int fd) {
        if (fd != INVALID_FD) {
            CompilerDirectives.transferToInterpreterAndInvalidate();
            try {
                context.getPosixSupport().close(fd);
            } catch (PosixException e) {
                // ignore
            }
        }
    }

    public static class TimeoutHelper {
        long startNano;
        long initialTimeoutNs;

        public TimeoutHelper(long initialTimeoutNs) {
            this.initialTimeoutNs = initialTimeoutNs;
        }

        public long checkAndGetRemainingTimeoutNs(Frame frame, Node inliningTaget, PConstructAndRaiseNode.Lazy constructAndRaiseNode) {
            if (startNano == 0) {
                startNano = TimeUtils.nanoTime();
                return initialTimeoutNs;
            } else {
                long remainingNs = initialTimeoutNs - (TimeUtils.nanoTime() - startNano);
                if (remainingNs <= 0) {
                    throw constructAndRaiseNode.get(inliningTaget).raiseTimeoutError(frame, ErrorMessages.TIMED_OUT);
                }
                return remainingNs;
            }
        }

        public Timeval checkAndGetRemainingTimeval(Frame frame, Node inliningTarget, PConstructAndRaiseNode.Lazy constructAndRaiseNode) {
            return TimeUtils.pyTimeAsTimeval(checkAndGetRemainingTimeoutNs(frame, inliningTarget, constructAndRaiseNode));
        }
    }
}
