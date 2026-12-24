/*
 * Copyright (c) 2018, 2026, Oracle and/or its affiliates. All rights reserved.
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
package com.oracle.graal.python.builtins.modules;

import static com.oracle.graal.python.builtins.PythonBuiltinClassType.OSError;
import static com.oracle.graal.python.builtins.PythonBuiltinClassType.OverflowError;
import static com.oracle.graal.python.builtins.PythonBuiltinClassType.SocketGAIError;
import static com.oracle.graal.python.builtins.PythonBuiltinClassType.SocketHError;
import static com.oracle.graal.python.builtins.PythonBuiltinClassType.TypeError;
import static com.oracle.graal.python.builtins.PythonBuiltinClassType.ValueError;
import static com.oracle.graal.python.nodes.BuiltinNames.J__SOCKET;
import static com.oracle.graal.python.nodes.BuiltinNames.T__SOCKET;
import static com.oracle.graal.python.nodes.StringLiterals.T_EMPTY_STRING;
import static com.oracle.graal.python.nodes.StringLiterals.T_ZERO;
import static com.oracle.graal.python.runtime.PosixConstants.AF_INET;
import static com.oracle.graal.python.runtime.PosixConstants.AF_INET6;
import static com.oracle.graal.python.runtime.PosixConstants.AF_UNSPEC;
import static com.oracle.graal.python.runtime.PosixConstants.AI_CANONNAME;
import static com.oracle.graal.python.runtime.PosixConstants.AI_NUMERICHOST;
import static com.oracle.graal.python.runtime.PosixConstants.INADDR_ANY;
import static com.oracle.graal.python.runtime.PosixConstants.NI_DGRAM;
import static com.oracle.graal.python.runtime.PosixConstants.NI_NAMEREQD;
import static com.oracle.graal.python.runtime.PosixConstants.AF_UNIX;
import static com.oracle.graal.python.runtime.PosixConstants.SOCK_DGRAM;
import static com.oracle.graal.python.runtime.PosixConstants.SOCK_STREAM;
import static com.oracle.graal.python.util.PythonUtils.TS_ENCODING;
import static com.oracle.graal.python.util.PythonUtils.toTruffleStringUncached;
import static com.oracle.graal.python.util.PythonUtils.tsLiteral;

import java.nio.ByteOrder;
import java.util.List;

import com.oracle.graal.python.PythonLanguage;
import com.oracle.graal.python.annotations.ArgumentClinic;
import com.oracle.graal.python.annotations.Builtin;
import com.oracle.graal.python.annotations.PythonOS;
import com.oracle.graal.python.builtins.CoreFunctions;
import com.oracle.graal.python.builtins.Python3Core;
import com.oracle.graal.python.builtins.PythonBuiltinClassType;
import com.oracle.graal.python.builtins.PythonBuiltins;
import com.oracle.graal.python.builtins.objects.PNone;
import com.oracle.graal.python.builtins.objects.buffer.PythonBufferAccessLibrary;
import com.oracle.graal.python.builtins.objects.bytes.BytesNodes;
import com.oracle.graal.python.builtins.objects.bytes.PBytes;
import com.oracle.graal.python.builtins.objects.common.SequenceStorageNodes;
import com.oracle.graal.python.builtins.objects.exception.OSErrorEnum;
import com.oracle.graal.python.builtins.objects.list.PList;
import com.oracle.graal.python.builtins.objects.module.PythonModule;
import com.oracle.graal.python.builtins.objects.socket.PSocket;
import com.oracle.graal.python.builtins.objects.socket.SocketNodes;
import com.oracle.graal.python.builtins.objects.socket.SocketNodes.IdnaFromStringOrBytesConverterNode;
import com.oracle.graal.python.builtins.objects.socket.SocketUtils;
import com.oracle.graal.python.builtins.objects.type.TypeNodes;
import com.oracle.graal.python.builtins.objects.tuple.PTuple;
import com.oracle.graal.python.lib.PyBufferRelease;
import com.oracle.graal.python.lib.PyLongAsIntNode;
import com.oracle.graal.python.lib.PyLongAsLongNode;
import com.oracle.graal.python.lib.PyObjectGetBuffer;
import com.oracle.graal.python.lib.PyTupleCheckNode;
import com.oracle.graal.python.nodes.ErrorMessages;
import com.oracle.graal.python.nodes.PConstructAndRaiseNode;
import com.oracle.graal.python.nodes.PGuards;
import com.oracle.graal.python.nodes.PRaiseNode;
import com.oracle.graal.python.nodes.builtins.TupleNodes.GetTupleStorage;
import com.oracle.graal.python.nodes.function.PythonBuiltinBaseNode;
import com.oracle.graal.python.nodes.function.PythonBuiltinNode;
import com.oracle.graal.python.nodes.function.builtins.PythonBinaryBuiltinNode;
import com.oracle.graal.python.nodes.function.builtins.PythonBinaryClinicBuiltinNode;
import com.oracle.graal.python.nodes.function.builtins.PythonClinicBuiltinNode;
import com.oracle.graal.python.nodes.function.builtins.PythonTernaryClinicBuiltinNode;
import com.oracle.graal.python.nodes.function.builtins.PythonUnaryBuiltinNode;
import com.oracle.graal.python.nodes.function.builtins.PythonUnaryClinicBuiltinNode;
import com.oracle.graal.python.nodes.function.builtins.clinic.ArgumentClinicProvider;
import com.oracle.graal.python.nodes.util.CannotCastException;
import com.oracle.graal.python.nodes.util.CastToTruffleStringNode;
import com.oracle.graal.python.nodes.util.PosixSupportNodes;
import com.oracle.graal.python.runtime.GilNode;
import com.oracle.graal.python.runtime.PosixConstants;
import com.oracle.graal.python.runtime.PosixSupport;
import com.oracle.graal.python.runtime.PosixSupport.AddrInfoCursor;
import com.oracle.graal.python.runtime.PosixSupport.GetAddrInfoException;
import com.oracle.graal.python.runtime.PosixSupport.Inet4SockAddr;
import com.oracle.graal.python.runtime.PosixSupport.Inet6SockAddr;
import com.oracle.graal.python.runtime.PosixSupport.PosixException;
import com.oracle.graal.python.runtime.PosixSupport.UniversalSockAddr;
import com.oracle.graal.python.runtime.PythonContext;
import com.oracle.graal.python.runtime.object.PFactory;
import com.oracle.graal.python.runtime.sequence.storage.ObjectSequenceStorage;
import com.oracle.graal.python.runtime.sequence.storage.SequenceStorage;
import com.oracle.graal.python.util.TimeUtils;
import com.oracle.truffle.api.CompilerDirectives;
import com.oracle.truffle.api.CompilerDirectives.TruffleBoundary;
import com.oracle.truffle.api.dsl.Bind;
import com.oracle.truffle.api.dsl.Cached;
import com.oracle.truffle.api.dsl.Fallback;
import com.oracle.truffle.api.dsl.GenerateNodeFactory;
import com.oracle.truffle.api.dsl.ImportStatic;
import com.oracle.truffle.api.dsl.NeverDefault;
import com.oracle.truffle.api.dsl.NodeFactory;
import com.oracle.truffle.api.dsl.Specialization;
import com.oracle.truffle.api.frame.VirtualFrame;
import com.oracle.truffle.api.library.CachedLibrary;
import com.oracle.truffle.api.memory.ByteArraySupport;
import com.oracle.truffle.api.nodes.LoopNode;
import com.oracle.truffle.api.nodes.Node;
import com.oracle.truffle.api.profiles.InlinedConditionProfile;
import com.oracle.truffle.api.profiles.InlinedExactClassProfile;
import com.oracle.truffle.api.strings.TruffleString;

@CoreFunctions(defineModule = J__SOCKET)
public final class SocketModuleBuiltins extends PythonBuiltins {
    private static final TruffleString T_SOCKET_GETHOSTNAME = tsLiteral("socket.gethostname");
    private static final TruffleString T_SOCKET_GETHOSTBYADDR = tsLiteral("socket.gethostbyaddr");
    private static final TruffleString T_SOCKET_GETHOSTBYNAME = tsLiteral("socket.gethostbyname");
    private static final TruffleString T_SOCKET_GETSERVBYNAME = tsLiteral("socket.getservbyname");
    private static final TruffleString T_SOCKET_GETSERVBYPORT = tsLiteral("socket.getservbyport");
    private static final TruffleString T_SOCKET_GETNAMEINFO = tsLiteral("socket.getnameinfo");
    private static final TruffleString T_SOCKET_GETADDRINFO = tsLiteral("socket.getaddrinfo");

    @Override
    protected List<? extends NodeFactory<? extends PythonBuiltinBaseNode>> getNodeFactories() {
        return SocketModuleBuiltinsFactory.getFactories();
    }

    @TruffleBoundary
    static int findProtocolByName(Node raisingNode, String protocolName) {
        String protoConstant = "IPPROTO_" + protocolName.toUpperCase();
        for (PosixConstants.IntConstant constant : PosixConstants.ipProto) {
            if (constant.defined && constant.name.equals(protoConstant)) {
                return constant.getValueIfDefined();
            }
        }
        throw PRaiseNode.raiseStatic(raisingNode, OSError, ErrorMessages.SERVICE_PROTO_NOT_FOUND);
    }

    @Override
    public void initialize(Python3Core core) {
        super.initialize(core);
        addBuiltinConstant("SocketType", PythonBuiltinClassType.PSocket);
        addBuiltinConstant("error", PythonBuiltinClassType.OSError);
        addBuiltinConstant("timeout", PythonBuiltinClassType.TimeoutError);
        addBuiltinConstant("has_ipv6", true);

        addConstant(PosixConstants.SOL_SOCKET);
        // These constants don't come from any header, CPython also defines them literally
        addBuiltinConstant("SOL_IP", 0);
        addBuiltinConstant("SOL_TCP", 6);
        addBuiltinConstant("SOL_UDP", 17);

        addConstant(PosixConstants.SOMAXCONN);

        addConstants(PosixConstants.socketType);
        addConstants(PosixConstants.socketFamily);
        addConstants(PosixConstants.socketOptions);
        addConstants(PosixConstants.gaiFlags);
        addConstants(PosixConstants.gaiErrors);
        addConstants(PosixConstants.niFlags);
        addConstants(PosixConstants.ipProto);
        addConstants(PosixConstants.tcpOptions);
        addConstants(PosixConstants.shutdownHow);
        addConstants(PosixConstants.ip4Address);
        addConstants(PosixConstants.ipv6Options);
    }

    @Override
    public void postInitialize(Python3Core core) {
        PythonModule module = core.lookupBuiltinModule(T__SOCKET);
        module.setModuleState(-1L);
        if (PythonLanguage.getPythonOS() == PythonOS.PLATFORM_WIN32 ||
                        core.getContext().getPosixSupport().getBackend().toJavaStringUncached().equals("java")) {
            module.setAttribute(toTruffleStringUncached(PosixConstants.AF_UNIX.name), PNone.NO_VALUE);
        }
    }

    private void addConstants(PosixConstants.IntConstant[] constants) {
        for (PosixConstants.IntConstant constant : constants) {
            addConstant(constant);
        }
    }

    private void addConstant(PosixConstants.IntConstant constant) {
        if (constant.defined) {
            addBuiltinConstant(constant.name, constant.getValueIfDefined());
        }
    }

    @Builtin(name = "getdefaulttimeout", minNumOfPositionalArgs = 1, declaresExplicitSelf = true)
    @GenerateNodeFactory
    public abstract static class GetDefaultTimeoutNode extends PythonUnaryBuiltinNode {
        @Specialization
        static Object get(PythonModule module) {
            long timeout = module.getModuleState(Long.class);
            return timeout < 0 ? PNone.NONE : TimeUtils.pyTimeAsSecondsDouble(timeout);
        }
    }

    @Builtin(name = "setdefaulttimeout", minNumOfPositionalArgs = 2, declaresExplicitSelf = true)
    @GenerateNodeFactory
    public abstract static class SetDefaultTimeoutNode extends PythonBinaryBuiltinNode {
        @Specialization
        static Object set(VirtualFrame frame, PythonModule module, Object value,
                        @Bind Node inliningTarget,
                        @Cached SocketNodes.ParseTimeoutNode parseTimeoutNode) {
            long timeout = parseTimeoutNode.execute(frame, inliningTarget, value);
            module.setModuleState(timeout);
            return PNone.NONE;
        }
    }

    @Builtin(name = "socketpair", minNumOfPositionalArgs = 0, parameterNames = {"family", "type", "proto"}, os = PythonOS.PLATFORM_LINUX)
    @Builtin(name = "socketpair", minNumOfPositionalArgs = 0, parameterNames = {"family", "type", "proto"}, os = PythonOS.PLATFORM_DARWIN)
    @ArgumentClinic(name = "family", conversion = ArgumentClinic.ClinicConversion.Int, defaultValue = "-1")
    @ArgumentClinic(name = "type", conversion = ArgumentClinic.ClinicConversion.Int, defaultValue = "1")
    @ArgumentClinic(name = "proto", conversion = ArgumentClinic.ClinicConversion.Int, defaultValue = "0")
    @GenerateNodeFactory
    public abstract static class SocketPairNode extends PythonTernaryClinicBuiltinNode {

        @Override
        protected ArgumentClinicProvider getArgumentClinic() {
            return SocketModuleBuiltinsClinicProviders.SocketPairNodeClinicProviderGen.INSTANCE;
        }

        @Specialization
        static Object socketpair(VirtualFrame frame, int familyIn, int typeIn, int protoIn,
                        @Bind PythonContext context,
                        @Bind Node inliningTarget,
                        @Cached GilNode gil,
                        @Cached TypeNodes.GetInstanceShape getInstanceShape,
                        @Cached PConstructAndRaiseNode.Lazy constructAndRaiseNode) {
            int family = familyIn;
            if (family == -1) {
                if (AF_UNIX.defined) {
                    family = AF_UNIX.value;
                } else {
                    family = AF_INET.value;
                }
            }
            int type = typeIn == -1 ? SOCK_STREAM.value : typeIn;
            int proto = protoIn;
            int[] fds;
            gil.release(true);
            try {
                fds = context.getPosixSupport().socketpair(family, type, proto);
            } catch (PosixException e) {
                gil.acquire();
                throw constructAndRaiseNode.get(inliningTarget).raiseOSErrorFromPosixException(frame, e);
            } finally {
                gil.acquire();
            }
            Object socketType = context.getCore().lookupType(PythonBuiltinClassType.PSocket);
            PSocket s0 = null;
            PSocket s1 = null;
            try {
                s0 = SocketUtils.createSocketFromFd(context, socketType, getInstanceShape.execute(socketType), fds[0], family, type, proto);
                s1 = SocketUtils.createSocketFromFd(context, socketType, getInstanceShape.execute(socketType), fds[1], family, type, proto);
                return PFactory.createTuple(context.getLanguage(inliningTarget), new Object[]{s0, s1});
            } catch (Exception e) {
                CompilerDirectives.transferToInterpreterAndInvalidate();
                if (s0 != null) {
                    SocketUtils.closeFdOnFailure(context, s0.getFd());
                } else {
                    SocketUtils.closeFdOnFailure(context, fds[0]);
                }
                if (s1 == null) {
                    SocketUtils.closeFdOnFailure(context, fds[1]);
                }
                if (e instanceof RuntimeException runtimeException) {
                    throw runtimeException;
                }
                throw CompilerDirectives.shouldNotReachHere(e);
            }
        }
    }

    @Builtin(name = "gethostname")
    @GenerateNodeFactory
    public abstract static class GetHostnameNode extends PythonBuiltinNode {
        @Specialization
        static TruffleString doGeneric(VirtualFrame frame,
                        @Bind PythonContext context,
                        @Bind Node inliningTarget,
                        @Cached SysModuleBuiltins.AuditNode auditNode,
                        @Cached GilNode gil,
                        @Cached PosixSupportNodes.GetCStringAsStringNode getCStringAsStringNode,
                        @Cached PConstructAndRaiseNode.Lazy constructAndRaiseNode) {
            auditNode.audit(frame, inliningTarget, T_SOCKET_GETHOSTNAME);
            try {
                Object hostname;
                gil.release(true);
                try {
                    hostname = context.getPosixSupport().gethostname();
                } finally {
                    gil.acquire();
                }
                return getCStringAsStringNode.execute(inliningTarget, context.getPosixSupport(), hostname);
            } catch (PosixException e) {
                throw constructAndRaiseNode.get(inliningTarget).raiseOSErrorFromPosixException(frame, e);
            }
        }
    }

    @Builtin(name = "gethostbyaddr", minNumOfPositionalArgs = 1)
    @GenerateNodeFactory
    public abstract static class GetHostByAddrNode extends PythonUnaryBuiltinNode {
        @Specialization
        static Object doGeneric(VirtualFrame frame, Object ip,
                        @Bind PythonContext context,
                        @Bind Node inliningTarget,
                        @Cached("createIdnaConverter()") IdnaFromStringOrBytesConverterNode idnaConverter,
                        @Cached SocketNodes.SetIpAddrNode setIpAddrNode,
                        @Cached SequenceStorageNodes.AppendNode appendNode,
                        @Cached SocketNodes.MakeIpAddrNode makeIpAddrNode,
                        @Cached PosixSupportNodes.GetCStringAsStringNode getCStringAsStringNode,
                        @Cached PosixSupportNodes.CreateCStringFromStringNode createCStringFromStringNode,
                        @Cached PConstructAndRaiseNode.Lazy constructAndRaiseNode,
                        @Cached SysModuleBuiltins.AuditNode auditNode,
                        @Cached GilNode gil) {
            /*
             * TODO this uses getnameinfo and getaddrinfo to emulate the legacy gethostbyaddr. We
             * might want to use the legacy API in the future
             */
            auditNode.audit(frame, inliningTarget, T_SOCKET_GETHOSTBYADDR, ip);
            UniversalSockAddr addr = setIpAddrNode.execute(frame, idnaConverter.execute(frame, ip), AF_UNSPEC.value);
            int family = addr.getFamily();
            try {
                Object[] getnameinfoResult = context.getPosixSupport().getnameinfo(addr, NI_NAMEREQD.value);
                TruffleString hostname = getCStringAsStringNode.execute(inliningTarget, context.getPosixSupport(), getnameinfoResult[0]);

                SequenceStorage storage = new ObjectSequenceStorage(5);

                try {
                    AddrInfoCursor cursor;
                    Object zero = createCStringFromStringNode.execute(inliningTarget, context.getPosixSupport(), T_ZERO);
                    gil.release(true);
                    try {
                        cursor = context.getPosixSupport().getaddrinfo(getnameinfoResult[0], zero,
                                        family, 0, 0, 0);
                    } finally {
                        gil.acquire();
                    }
                    try {
                        do {
                            UniversalSockAddr forwardAddr = cursor.getSockAddr();
                            storage = appendNode.execute(inliningTarget, storage, makeIpAddrNode.execute(frame, inliningTarget, forwardAddr), SequenceStorageNodes.ListGeneralizationNode.SUPPLIER);
                        } while (cursor.next());
                        LoopNode.reportLoopCount(inliningTarget, storage.length());
                    } finally {
                        cursor.release();
                    }
                } catch (GetAddrInfoException e1) {
                    // Ignore failing forward lookup and return at least the hostname
                }
                PythonLanguage language = context.getLanguage(inliningTarget);
                return PFactory.createTuple(language, new Object[]{hostname, PFactory.createList(language), PFactory.createList(language, storage)});
            } catch (GetAddrInfoException e) {
                // TODO convert error code from gaierror to herror
                throw constructAndRaiseNode.get(inliningTarget).executeWithArgsOnly(frame, SocketHError, new Object[]{1, e.getMessageAsTruffleString()});
            } catch (PosixException e) {
                throw constructAndRaiseNode.get(inliningTarget).raiseOSErrorFromPosixException(frame, e);
            }
        }

        @NeverDefault
        protected static IdnaFromStringOrBytesConverterNode createIdnaConverter() {
            return IdnaFromStringOrBytesConverterNode.create("gethostbyname", 1);
        }
    }

    @Builtin(name = "gethostbyname", minNumOfPositionalArgs = 1, numOfPositionalOnlyArgs = 1, parameterNames = {"name"})
    @GenerateNodeFactory
    public abstract static class GetHostByNameNode extends PythonUnaryBuiltinNode {
        @Specialization
        static TruffleString getHostByName(VirtualFrame frame, Object nameObj,
                        @Bind PythonContext context,
                        @Bind Node inliningTarget,
                        @Cached("createIdnaConverter()") IdnaFromStringOrBytesConverterNode idnaConverter,
                        @Cached SysModuleBuiltins.AuditNode auditNode,
                        @Cached SocketNodes.SetIpAddrNode setIpAddrNode,
                        @Cached PosixSupportNodes.GetCStringAsStringNode getCStringAsStringNode,
                        @Cached PConstructAndRaiseNode.Lazy constructAndRaiseNode) {
            byte[] name = idnaConverter.execute(frame, nameObj);
            auditNode.audit(frame, inliningTarget, T_SOCKET_GETHOSTBYNAME, PFactory.createTuple(context.getLanguage(inliningTarget), new Object[]{nameObj}));
            UniversalSockAddr addr = setIpAddrNode.execute(frame, name, AF_INET.value);
            Inet4SockAddr inet4SockAddr = addr.asInet4SockAddr();
            try {
                return getCStringAsStringNode.execute(inliningTarget, context.getPosixSupport(), context.getPosixSupport().inet_ntop(AF_INET.value, inet4SockAddr.getAddressAsBytes()));
            } catch (PosixException e) {
                throw constructAndRaiseNode.get(inliningTarget).raiseOSErrorFromPosixException(frame, e);
            }
        }

        @NeverDefault
        protected static IdnaFromStringOrBytesConverterNode createIdnaConverter() {
            return IdnaFromStringOrBytesConverterNode.create("gethostbyname", 1);
        }
    }

    @Builtin(name = "gethostbyname_ex", minNumOfPositionalArgs = 1)
    @GenerateNodeFactory
    public abstract static class GetHostByNameExNode extends PythonUnaryBuiltinNode {
        @Specialization
        static Object get(VirtualFrame frame, Object nameObj,
                        @Bind PythonContext context,
                        @Bind Node inliningTarget,
                        @Cached("createIdnaConverter()") IdnaFromStringOrBytesConverterNode idnaConverter,
                        @Cached SysModuleBuiltins.AuditNode auditNode,
                        @Cached PosixSupportNodes.GetCStringAsStringNode getCStringAsStringNode,
                        @Cached PConstructAndRaiseNode.Lazy constructAndRaiseNode) {
            byte[] name = idnaConverter.execute(frame, nameObj);
            // The event name is really without the _ex, it's not a copy-paste error
            auditNode.audit(frame, inliningTarget, T_SOCKET_GETHOSTBYNAME, PFactory.createTuple(context.getLanguage(inliningTarget), new Object[]{nameObj}));
            /*
             * TODO this uses getaddrinfo to emulate the legacy gethostbyname. It doesn't support
             * aliases and multiple addresses. We might want to use the legacy gethostbyname_r API
             * in the future
             */
            try {
                PosixSupport posixSupport = context.getPosixSupport();
                AddrInfoCursor cursor = posixSupport.getaddrinfo(posixSupport.createCStringFromBytes(name),
                                null, AF_INET.value, 0, 0, AI_CANONNAME.value);
                try {
                    TruffleString canonName = getCStringAsStringNode.execute(inliningTarget, posixSupport, cursor.getCanonName());
                    Inet4SockAddr inet4SockAddr = cursor.getSockAddr().asInet4SockAddr();
                    TruffleString addr = getCStringAsStringNode.execute(inliningTarget, posixSupport, posixSupport.inet_ntop(AF_INET.value, inet4SockAddr.getAddressAsBytes()));
                    // getaddrinfo doesn't support aliases
                    PList aliases = PFactory.createList(context.getLanguage(inliningTarget));
                    // we support just one address for now
                    PList addrs = PFactory.createList(context.getLanguage(inliningTarget), new Object[]{addr});
                    return PFactory.createTuple(context.getLanguage(inliningTarget), new Object[]{canonName, aliases, addrs});
                } finally {
                    cursor.release();
                }
            } catch (GetAddrInfoException e) {
                throw constructAndRaiseNode.get(inliningTarget).executeWithArgsOnly(frame, SocketGAIError, new Object[]{e.getErrorCode(), e.getMessageAsTruffleString()});
            } catch (PosixException e) {
                throw constructAndRaiseNode.get(inliningTarget).raiseOSErrorFromPosixException(frame, e);
            }
        }

        @NeverDefault
        protected static IdnaFromStringOrBytesConverterNode createIdnaConverter() {
            return IdnaFromStringOrBytesConverterNode.create("gethostbyname_ex", 1);
        }
    }

    @Builtin(name = "getservbyname", minNumOfPositionalArgs = 1, numOfPositionalOnlyArgs = 2, parameterNames = {"servicename", "protocolname"})
    @ArgumentClinic(name = "servicename", conversion = ArgumentClinic.ClinicConversion.TString)
    @ArgumentClinic(name = "protocolname", conversion = ArgumentClinic.ClinicConversion.TString, defaultValue = "PNone.NO_VALUE")
    @GenerateNodeFactory
    public abstract static class GetServByNameNode extends PythonBinaryClinicBuiltinNode {
        @Specialization
        static Object getServByName(VirtualFrame frame, TruffleString serviceName, Object protocolNameObj,
                        @Bind Node inliningTarget,
                        @Cached InlinedConditionProfile noneProtocol,
                        @Bind PythonContext context,
                        @Cached TruffleString.ToJavaStringNode toJavaStringNode,
                        @Cached SysModuleBuiltins.AuditNode auditNode,
                        @Cached GilNode gil,
                        @Cached PosixSupportNodes.CreateCStringFromStringNode createCStringFromStringNode,
                        @Cached PConstructAndRaiseNode.Lazy constructAndRaiseNode,
                        @Cached PRaiseNode raiseNode) {
            TruffleString protocolName;
            if (noneProtocol.profile(inliningTarget, PGuards.isNoValue(protocolNameObj))) {
                protocolName = null;
            } else {
                // clinic should ensure that it can only be a TruffleString
                protocolName = (TruffleString) protocolNameObj;
            }

            /*
             * TODO this uses getaddrinfo to emulate the legacy getservbyname. We might want to use
             * the legacy API in the future
             */
            auditNode.audit(frame, inliningTarget, T_SOCKET_GETSERVBYNAME, serviceName, protocolName != null ? protocolName : T_EMPTY_STRING);

            int protocol = 0;
            if (protocolName != null) {
                protocol = findProtocolByName(inliningTarget, toJavaStringNode.execute(protocolName));
            }

            try {
                PosixSupport posixSupport = context.getPosixSupport();
                Object service = createCStringFromStringNode.execute(inliningTarget, posixSupport, serviceName);
                gil.release(true);
                AddrInfoCursor cursor;
                try {
                    cursor = posixSupport.getaddrinfo(null, service, AF_INET.value, 0, protocol, 0);
                } finally {
                    gil.acquire();
                }
                try {
                    UniversalSockAddr addr = cursor.getSockAddr();
                    return addr.asInet4SockAddr().getPort();
                } finally {
                    cursor.release();
                }
            } catch (GetAddrInfoException e) {
                throw raiseNode.raise(inliningTarget, OSError, ErrorMessages.SERVICE_PROTO_NOT_FOUND);
            } catch (PosixException e) {
                throw constructAndRaiseNode.get(inliningTarget).raiseOSErrorFromPosixException(frame, e);
            }
        }

        @Override
        protected ArgumentClinicProvider getArgumentClinic() {
            return SocketModuleBuiltinsClinicProviders.GetServByNameNodeClinicProviderGen.INSTANCE;
        }
    }

    @Builtin(name = "getservbyport", minNumOfPositionalArgs = 1, numOfPositionalOnlyArgs = 2, parameterNames = {"port", "protocolname"})
    @ArgumentClinic(name = "port", conversion = ArgumentClinic.ClinicConversion.Int)
    @ArgumentClinic(name = "protocolname", conversion = ArgumentClinic.ClinicConversion.TString, defaultValue = "PNone.NO_VALUE")
    @GenerateNodeFactory
    public abstract static class GetServByPortNode extends PythonBinaryClinicBuiltinNode {

        public static final TruffleString T_UDP = tsLiteral("udp");

        @Specialization
        Object getServByPort(VirtualFrame frame, int port, Object protocolNameObj,
                        @Bind Node inliningTarget,
                        @Cached InlinedConditionProfile nonProtocol,
                        @Cached TruffleString.EqualNode equalNode,
                        @Cached SysModuleBuiltins.AuditNode auditNode,
                        @Cached GilNode gil,
                        @Cached PosixSupportNodes.GetCStringAsStringNode getCStringAsStringNode,
                        @Cached PConstructAndRaiseNode.Lazy constructAndRaiseNode,
                        @Cached PRaiseNode raiseNode) {
            TruffleString protocolName;
            if (nonProtocol.profile(inliningTarget, PGuards.isNoValue(protocolNameObj))) {
                protocolName = null;
            } else {
                // argument clinic should ensure that it can only be a TruffleString
                protocolName = (TruffleString) protocolNameObj;
            }

            /*
             * TODO this uses getnameinfo to emulate the legacy getservbyport. We might want to use
             * the legacy API in the future
             */
            if (port < 0 || port > 0xffff) {
                throw raiseNode.raise(inliningTarget, OverflowError, ErrorMessages.S_PORT_RANGE, "getservbyport");
            }
            auditNode.audit(frame, inliningTarget, T_SOCKET_GETSERVBYPORT, port, protocolName != null ? protocolName : T_EMPTY_STRING);

            try {
                Object[] result;
                gil.release(true);
                try {
                    UniversalSockAddr addr = getPosixSupport().createUniversalSockAddrInet4(new Inet4SockAddr(port, INADDR_ANY.value));
                    int flags = 0;
                    if (protocolName != null && equalNode.execute(protocolName, T_UDP, TS_ENCODING)) {
                        flags |= NI_DGRAM.value;
                    }
                    result = getPosixSupport().getnameinfo(addr, flags);
                } finally {
                    gil.acquire();
                }
                TruffleString name = getCStringAsStringNode.execute(inliningTarget, getPosixSupport(), result[1]);
                checkName(name);
                return name;
            } catch (GetAddrInfoException e) {
                throw raiseNode.raise(inliningTarget, OSError, ErrorMessages.SERVICE_PROTO_NOT_FOUND);
            } catch (PosixException e) {
                throw constructAndRaiseNode.get(inliningTarget).raiseOSErrorFromPosixException(frame, e);
            }
        }

        @TruffleBoundary
        private void checkName(TruffleString name) {
            if (name.toJavaStringUncached().matches("^\\d+$")) {
                throw PRaiseNode.raiseStatic(this, OSError, ErrorMessages.SERVICE_PROTO_NOT_FOUND);
            }
        }

        @Override
        protected ArgumentClinicProvider getArgumentClinic() {
            return SocketModuleBuiltinsClinicProviders.GetServByPortNodeClinicProviderGen.INSTANCE;
        }
    }

    @Builtin(name = "getnameinfo", minNumOfPositionalArgs = 2, numOfPositionalOnlyArgs = 2, parameterNames = {"sockaddr", "flags"})
    @ArgumentClinic(name = "flags", conversion = ArgumentClinic.ClinicConversion.Int)
    @GenerateNodeFactory
    @ImportStatic(PGuards.class)
    public abstract static class GetNameInfoNode extends PythonBinaryClinicBuiltinNode {
        @Specialization(guards = "tupleCheckNode.execute(inliningTarget, sockaddr)", limit = "1")
        static Object getNameInfo(VirtualFrame frame, Object sockaddr, int flags,
                        @Bind Node inliningTarget,
                        @Bind PythonContext context,
                        @SuppressWarnings("unused") @Cached PyTupleCheckNode tupleCheckNode,
                        @Cached GetTupleStorage getTupleStorage,
                        @Cached GilNode gil,
                        @Cached SequenceStorageNodes.GetItemScalarNode getItem,
                        @Cached CastToTruffleStringNode castAddress,
                        @Cached PyLongAsIntNode asIntNode,
                        @Cached PosixSupportNodes.CreateCStringFromStringNode createCStringFromStringNode,
                        @Cached PosixSupportNodes.GetCStringAsStringNode getCStringAsStringNode,
                        @Cached SysModuleBuiltins.AuditNode auditNode,
                        @Cached PConstructAndRaiseNode.Lazy constructAndRaiseNode,
                        @Cached TruffleString.FromLongNode fromLongNode,
                        @Cached PRaiseNode raiseNode) {
            SequenceStorage addr = getTupleStorage.execute(inliningTarget, sockaddr);
            int addrLen = addr.length();
            if (addrLen < 2 || addrLen > 4) {
                throw raiseNode.raise(inliningTarget, TypeError, ErrorMessages.ILLEGAL_SOCKET_ADDR_ARG, "getnameinfo()");
            }
            TruffleString address;
            int port, flowinfo = 0, scopeid = 0;
            Object arg0 = getItem.execute(inliningTarget, addr, 0);
            try {
                address = castAddress.execute(inliningTarget, arg0);
            } catch (CannotCastException e) {
                throw raiseNode.raise(inliningTarget, TypeError, ErrorMessages.MUST_BE_STR_NOT_P, arg0);
            }
            port = asIntNode.execute(frame, inliningTarget, getItem.execute(inliningTarget, addr, 1));
            if (addrLen > 2) {
                flowinfo = asIntNode.execute(frame, inliningTarget, getItem.execute(inliningTarget, addr, 2));
                if (flowinfo < 0 || flowinfo > 0xfffff) {
                    throw raiseNode.raise(inliningTarget, OverflowError, ErrorMessages.S_FLOWINFO_RANGE, "getnameinfo");
                }
            }
            if (addrLen > 3) {
                scopeid = asIntNode.execute(frame, inliningTarget, getItem.execute(inliningTarget, addr, 3));
            }

            auditNode.audit(frame, inliningTarget, T_SOCKET_GETNAMEINFO, sockaddr);

            try {
                UniversalSockAddr resolvedAddr;
                int family;
                PosixSupport posixSupport = context.getPosixSupport();
                Object addressOpaque = createCStringFromStringNode.execute(inliningTarget, posixSupport, address);
                Object portOpaque = createCStringFromStringNode.execute(inliningTarget, posixSupport, fromLongNode.execute(port, TS_ENCODING, false));
                // TODO getaddrinfo lock?
                gil.release(true);
                try {
                    AddrInfoCursor cursor = posixSupport.getaddrinfo(addressOpaque, portOpaque,
                                    AF_UNSPEC.value, SOCK_DGRAM.value, 0, AI_NUMERICHOST.value);
                    try {
                        family = cursor.getFamily();
                        resolvedAddr = cursor.getSockAddr();
                        if (cursor.next()) {
                            throw raiseNode.raise(inliningTarget, OSError, ErrorMessages.SOCKADDR_RESOLVED_TO_MULTIPLE_ADDRESSES);
                        }
                    } finally {
                        cursor.release();
                    }
                } finally {
                    gil.acquire();
                }

                UniversalSockAddr queryAddr;
                if (family == AF_INET.value) {
                    if (addrLen != 2) {
                        throw raiseNode.raise(inliningTarget, OSError, ErrorMessages.IPV4_MUST_BE_2_TUPLE);
                    }
                    queryAddr = posixSupport.createUniversalSockAddrInet4(new Inet4SockAddr(port, resolvedAddr.asInet4SockAddr().getAddress()));
                } else if (family == AF_INET6.value) {
                    queryAddr = posixSupport.createUniversalSockAddrInet6(new Inet6SockAddr(port, resolvedAddr.asInet6SockAddr().getAddress(), flowinfo, scopeid));
                } else {
                    throw raiseNode.raise(inliningTarget, OSError, ErrorMessages.UNKNOWN_FAMILY);
                }

                Object[] getnameinfo = posixSupport.getnameinfo(queryAddr, flags);
                TruffleString host = getCStringAsStringNode.execute(inliningTarget, posixSupport, getnameinfo[0]);
                TruffleString service = getCStringAsStringNode.execute(inliningTarget, posixSupport, getnameinfo[1]);
                return PFactory.createTuple(context.getLanguage(inliningTarget), new Object[]{host, service});
            } catch (GetAddrInfoException e) {
                throw constructAndRaiseNode.get(inliningTarget).executeWithArgsOnly(frame, SocketGAIError, new Object[]{e.getErrorCode(), e.getMessageAsTruffleString()});
            } catch (PosixException e) {
                throw constructAndRaiseNode.get(inliningTarget).raiseOSErrorFromPosixException(frame, e);
            }
        }

        @Fallback
        @SuppressWarnings("unused")
        static Object error(Object sockaddr, Object flags,
                        @Bind Node inliningTarget) {
            throw PRaiseNode.raiseStatic(inliningTarget, TypeError, ErrorMessages.GETNAMEINFO_ARG1_MUST_BE_TUPLE);
        }

        @Override
        protected ArgumentClinicProvider getArgumentClinic() {
            return SocketModuleBuiltinsClinicProviders.GetNameInfoNodeClinicProviderGen.INSTANCE;
        }
    }

    @Builtin(name = "getaddrinfo", minNumOfPositionalArgs = 2, parameterNames = {"host", "port", "family", "type", "proto", "flags"})
    @ArgumentClinic(name = "family", conversion = ArgumentClinic.ClinicConversion.Int, defaultValue = "com.oracle.graal.python.runtime.PosixConstants.AF_UNSPEC.value")
    @ArgumentClinic(name = "type", conversion = ArgumentClinic.ClinicConversion.Int, defaultValue = "0")
    @ArgumentClinic(name = "proto", conversion = ArgumentClinic.ClinicConversion.Int, defaultValue = "0")
    @ArgumentClinic(name = "flags", conversion = ArgumentClinic.ClinicConversion.Int, defaultValue = "0")
    @GenerateNodeFactory
    public abstract static class GetAddrInfoNode extends PythonClinicBuiltinNode {
        @Specialization
        static Object getAddrInfo(VirtualFrame frame, Object hostObject, Object portObject, int family, int type, int proto, int flags,
                        @Bind Node inliningTarget,
                        @Bind PythonContext context,
                        @Cached InlinedExactClassProfile profile,
                        @Cached("createIdna()") IdnaFromStringOrBytesConverterNode idna,
                        @Cached PyLongAsLongNode asLongNode,
                        @Cached CastToTruffleStringNode castToString,
                        @Cached BytesNodes.ToBytesNode toBytes,
                        @Cached SysModuleBuiltins.AuditNode auditNode,
                        @Cached GilNode gil,
                        @Cached SocketNodes.MakeSockAddrNode makeSockAddrNode,
                        @Cached SequenceStorageNodes.AppendNode appendNode,
                        @Cached TruffleString.FromLongNode fromLongNode,
                        @Cached PosixSupportNodes.CreateCStringFromStringNode createCStringFromStringNode,
                        @Cached PosixSupportNodes.GetCStringAsStringNode getCStringAsStringNode,
                        @Cached PConstructAndRaiseNode.Lazy constructAndRaiseNode,
                        @Cached PRaiseNode raiseNode) {
            Object host = null;
            PosixSupport posixSupport = context.getPosixSupport();
            if (hostObject != PNone.NONE) {
                host = posixSupport.createCStringFromBytes(idna.execute(frame, hostObject));
            }

            Object port;
            Object portObjectProfiled = profile.profile(inliningTarget, portObject);
            if (PGuards.canBeInteger(portObjectProfiled)) {
                port = createCStringFromStringNode.execute(inliningTarget, posixSupport, fromLongNode.execute(asLongNode.execute(frame, inliningTarget, portObjectProfiled), TS_ENCODING, false));
            } else if (PGuards.isString(portObjectProfiled)) {
                port = createCStringFromStringNode.execute(inliningTarget, posixSupport, castToString.execute(inliningTarget, portObjectProfiled));
            } else if (PGuards.isBytes(portObjectProfiled)) {
                port = posixSupport.createCStringFromBytes(toBytes.execute(frame, portObjectProfiled));
            } else if (portObject == PNone.NONE) {
                port = null;
            } else {
                throw raiseNode.raise(inliningTarget, OSError, ErrorMessages.INT_OR_STRING_EXPECTED);
            }

            auditNode.audit(frame, inliningTarget, T_SOCKET_GETADDRINFO, hostObject, portObjectProfiled, family, type, proto, flags);

            AddrInfoCursor cursor;
            try {
                // TODO getaddrinfo lock
                gil.release(true);
                try {
                    cursor = posixSupport.getaddrinfo(host, port, family, type, proto, flags);
                } finally {
                    gil.acquire();
                }
            } catch (GetAddrInfoException e) {
                throw constructAndRaiseNode.get(inliningTarget).executeWithArgsOnly(frame, SocketGAIError, new Object[]{e.getErrorCode(), e.getMessageAsTruffleString()});
            } catch (PosixException e) {
                throw constructAndRaiseNode.get(inliningTarget).raiseOSErrorFromPosixException(frame, e);
            }
            try {
                SequenceStorage storage = new ObjectSequenceStorage(5);
                do {
                    Object addr = makeSockAddrNode.execute(frame, inliningTarget, cursor.getSockAddr());
                    TruffleString canonName = T_EMPTY_STRING;
                    if (cursor.getCanonName() != null) {
                        canonName = getCStringAsStringNode.execute(inliningTarget, posixSupport, cursor.getCanonName());
                    }
                    PTuple tuple = PFactory.createTuple(context.getLanguage(inliningTarget),
                                    new Object[]{cursor.getFamily(), cursor.getSockType(), cursor.getProtocol(), canonName, addr});
                    storage = appendNode.execute(inliningTarget, storage, tuple, SequenceStorageNodes.ListGeneralizationNode.SUPPLIER);
                } while (cursor.next());
                LoopNode.reportLoopCount(inliningTarget, storage.length());
                return PFactory.createList(context.getLanguage(inliningTarget), storage);
            } finally {
                cursor.release();
            }
        }

        @NeverDefault
        protected static IdnaFromStringOrBytesConverterNode createIdna() {
            return IdnaFromStringOrBytesConverterNode.create("getaddrinfo", 1);
        }

        @Override
        protected ArgumentClinicProvider getArgumentClinic() {
            return SocketModuleBuiltinsClinicProviders.GetAddrInfoNodeClinicProviderGen.INSTANCE;
        }
    }

    @Builtin(name = "close", minNumOfPositionalArgs = 1, numOfPositionalOnlyArgs = 1, parameterNames = {"fd"})
    @GenerateNodeFactory
    abstract static class CloseNode extends PythonUnaryBuiltinNode {
        @Specialization
        static Object close(VirtualFrame frame, Object fdObj,
                        @Bind PythonContext context,
                        @Bind Node inliningTarget,
                        @Cached GilNode gil,
                        @Cached PyLongAsIntNode asIntNode,
                        @Cached PConstructAndRaiseNode.Lazy constructAndRaiseNode) {
            int fd = asIntNode.execute(frame, inliningTarget, fdObj);
            try {
                gil.release(true);
                try {
                    context.getPosixSupport().close(fd);
                } finally {
                    gil.acquire();
                }
            } catch (PosixException e) {
                // CPython ignores ECONNRESET on close
                if (!e.hasErrno(OSErrorEnum.ECONNRESET)) {
                    throw constructAndRaiseNode.get(inliningTarget).raiseOSErrorFromPosixException(frame, e);
                }
            }
            return PNone.NONE;
        }
    }

    @Builtin(name = "dup", minNumOfPositionalArgs = 1, numOfPositionalOnlyArgs = 1, parameterNames = {"fd"})
    @GenerateNodeFactory
    abstract static class DupNode extends PythonUnaryBuiltinNode {
        @Specialization
        static Object close(VirtualFrame frame, Object fdObj,
                        @Bind PythonContext context,
                        @Bind Node inliningTarget,
                        @Cached GilNode gil,
                        @Cached PyLongAsIntNode asIntNode,
                        @Cached PConstructAndRaiseNode.Lazy constructAndRaiseNode) {
            int fd = asIntNode.execute(frame, inliningTarget, fdObj);
            try {
                gil.release(true);
                try {
                    int dup = context.getPosixSupport().dup(fd);
                    try {
                        context.getPosixSupport().setInheritable(dup, false);
                    } catch (PosixException e1) {
                        try {
                            context.getPosixSupport().close(dup);
                        } catch (PosixException e2) {
                            // ignore
                        }
                    }
                    return dup;
                } finally {
                    gil.acquire();
                }
            } catch (PosixException e) {
                throw constructAndRaiseNode.get(inliningTarget).raiseOSErrorFromPosixException(frame, e);
            }
        }
    }

    @Builtin(name = "inet_aton", minNumOfPositionalArgs = 1, numOfPositionalOnlyArgs = 1, parameterNames = {"addr"})
    @ArgumentClinic(name = "addr", conversion = ArgumentClinic.ClinicConversion.TString)
    @GenerateNodeFactory
    abstract static class InetAtoNNode extends PythonUnaryClinicBuiltinNode {
        @Specialization
        static PBytes doConvert(TruffleString addr,
                        @Bind Node inliningTarget,
                        @Bind PythonContext context,
                        @Cached PosixSupportNodes.CreateCStringFromStringNode createCStringFromStringNode,
                        @Cached PRaiseNode raiseNode) {
            try {
                PosixSupport posixSupport = context.getPosixSupport();
                int converted = posixSupport.inet_aton(createCStringFromStringNode.execute(inliningTarget, posixSupport, addr));
                byte[] bytes = new byte[4];
                ByteArraySupport.bigEndian().putInt(bytes, 0, converted);
                return PFactory.createBytes(context.getLanguage(inliningTarget), bytes);
            } catch (PosixSupport.InvalidAddressException e) {
                throw raiseNode.raise(inliningTarget, OSError, ErrorMessages.ILLEGAL_IP_ADDR_STRING_TO_INET_ATON);
            }
        }

        @Override
        protected ArgumentClinicProvider getArgumentClinic() {
            return SocketModuleBuiltinsClinicProviders.InetAtoNNodeClinicProviderGen.INSTANCE;
        }
    }

    @Builtin(name = "inet_ntoa", minNumOfPositionalArgs = 1)
    @GenerateNodeFactory
    abstract static class InetNtoANode extends PythonUnaryBuiltinNode {
        @Specialization
        static TruffleString doGeneric(VirtualFrame frame, Object addr,
                        @Bind Node inliningTarget,
                        @Cached PyObjectGetBuffer getBuffer,
                        @CachedLibrary(limit = "1") PythonBufferAccessLibrary bufferLib,
                        @Bind PythonContext context,
                        @Cached PosixSupportNodes.GetCStringAsStringNode getCStringAsStringNode,
                        @Cached PRaiseNode raiseNode,
                        @Cached PyBufferRelease releaseBuffer) {
            Object buffer = getBuffer.executeReadonly(frame, addr);
            try {
                byte[] bytes = bufferLib.getInternalOrCopiedByteArray(buffer);
                int len = bufferLib.getBufferLength(buffer);
                if (len != 4) {
                    throw raiseNode.raise(inliningTarget, OSError, ErrorMessages.PACKED_IP_WRONG_LENGTH, "inet_ntoa");
                }
                PosixSupport posixSupport = context.getPosixSupport();
                Object result = posixSupport.inet_ntoa(ByteArraySupport.bigEndian().getInt(bytes, 0));
                return getCStringAsStringNode.execute(inliningTarget, posixSupport, result);
            } finally {
                releaseBuffer.execute(frame, buffer);
            }
        }
    }

    @Builtin(name = "inet_pton", minNumOfPositionalArgs = 2, numOfPositionalOnlyArgs = 2, parameterNames = {"family", "addr"})
    @ArgumentClinic(name = "family", conversion = ArgumentClinic.ClinicConversion.Int)
    @ArgumentClinic(name = "addr", conversion = ArgumentClinic.ClinicConversion.TString)
    @GenerateNodeFactory
    abstract static class InetPtoNNode extends PythonBinaryClinicBuiltinNode {
        @Specialization
        static PBytes doConvert(VirtualFrame frame, int family, TruffleString addr,
                        @Bind Node inliningTarget,
                        @Bind PythonContext context,
                        @Cached PosixSupportNodes.CreateCStringFromStringNode createCStringFromStringNode,
                        @Cached PConstructAndRaiseNode.Lazy constructAndRaiseNode,
                        @Cached PRaiseNode raiseNode) {
            try {
                PosixSupport posixSupport = context.getPosixSupport();
                byte[] bytes = posixSupport.inet_pton(family, createCStringFromStringNode.execute(inliningTarget, posixSupport, addr));
                return PFactory.createBytes(context.getLanguage(inliningTarget), bytes);
            } catch (PosixException e) {
                throw constructAndRaiseNode.get(inliningTarget).raiseOSErrorFromPosixException(frame, e);
            } catch (PosixSupport.InvalidAddressException e) {
                throw raiseNode.raise(inliningTarget, OSError, ErrorMessages.ILLEGAL_IP_ADDR_STRING_TO_INET_PTON);
            }
        }

        @Override
        protected ArgumentClinicProvider getArgumentClinic() {
            return SocketModuleBuiltinsClinicProviders.InetPtoNNodeClinicProviderGen.INSTANCE;
        }
    }

    @Builtin(name = "inet_ntop", minNumOfPositionalArgs = 2, numOfPositionalOnlyArgs = 2, parameterNames = {"family", "packed_ip"})
    @ArgumentClinic(name = "family", conversion = ArgumentClinic.ClinicConversion.Int)
    @GenerateNodeFactory
    abstract static class InetNtoPNode extends PythonBinaryClinicBuiltinNode {
        @Specialization
        static TruffleString doGeneric(VirtualFrame frame, int family, Object obj,
                        @Bind Node inliningTarget,
                        @Cached PyObjectGetBuffer getBuffer,
                        @CachedLibrary(limit = "1") PythonBufferAccessLibrary bufferLib,
                        @Bind PythonContext context,
                        @Cached PosixSupportNodes.GetCStringAsStringNode getCStringAsStringNode,
                        @Cached PConstructAndRaiseNode.Lazy constructAndRaiseNode,
                        @Cached PRaiseNode raiseNode,
                        @Cached PyBufferRelease releaseBuffer) {
            Object buffer = getBuffer.executeReadonly(frame, obj);
            try {
                byte[] bytes = bufferLib.getInternalOrCopiedByteArray(buffer);
                int len = bufferLib.getBufferLength(buffer);
                if (family == AF_INET.value) {
                    if (len != 4) {
                        throw raiseNode.raise(inliningTarget, ValueError, ErrorMessages.ILLEGAL_LENGTH_OF_PACKED_IP_ADDRS);
                    }
                } else if (family == AF_INET6.value) {
                    if (len != 16) {
                        throw raiseNode.raise(inliningTarget, ValueError, ErrorMessages.ILLEGAL_LENGTH_OF_PACKED_IP_ADDRS);
                    }
                } else {
                    throw raiseNode.raise(inliningTarget, ValueError, ErrorMessages.UNKNOWN_ADDR_FAMILY, family);
                }
                try {
                    PosixSupport posixSupport = context.getPosixSupport();
                    Object result = posixSupport.inet_ntop(family, bytes);
                    return getCStringAsStringNode.execute(inliningTarget, posixSupport, result);
                } catch (PosixException e) {
                    throw constructAndRaiseNode.get(inliningTarget).raiseOSErrorFromPosixException(frame, e);
                }
            } finally {
                releaseBuffer.execute(frame, buffer);
            }
        }

        @Override
        protected ArgumentClinicProvider getArgumentClinic() {
            return SocketModuleBuiltinsClinicProviders.InetNtoPNodeClinicProviderGen.INSTANCE;
        }
    }

    @Builtin(name = "ntohs", minNumOfPositionalArgs = 1)
    @Builtin(name = "htons", minNumOfPositionalArgs = 1)
    @GenerateNodeFactory
    abstract static class NToHSNode extends PythonUnaryBuiltinNode {
        @Specialization
        static int convert(VirtualFrame frame, Object xObj,
                        @Bind Node inliningTarget,
                        @Cached PyLongAsIntNode asIntNode,
                        @Cached PRaiseNode raiseNode) {
            int x = asIntNode.execute(frame, inliningTarget, xObj);
            if (x < 0) {
                throw raiseNode.raise(inliningTarget, OverflowError, ErrorMessages.NTOHS_CANT_CONVERT_NEG_PYTHON_INT);
            }
            if (x > 0xFFFF) {
                throw raiseNode.raise(inliningTarget, OverflowError, ErrorMessages.NTOHS_PYTHON_INT_TOO_LARGE_TO_CONVERT);
            }
            short i = (short) x;
            if (ByteOrder.nativeOrder() == ByteOrder.LITTLE_ENDIAN) {
                i = Short.reverseBytes(i);
            }
            return Short.toUnsignedInt(i);
        }
    }

    @Builtin(name = "ntohl", minNumOfPositionalArgs = 1)
    @Builtin(name = "htonl", minNumOfPositionalArgs = 1)
    @GenerateNodeFactory
    abstract static class NToHLNode extends PythonUnaryBuiltinNode {
        @Specialization
        static long convert(VirtualFrame frame, Object xObj,
                        @Bind Node inliningTarget,
                        @Cached PyLongAsLongNode asLongNode,
                        @Cached PRaiseNode raiseNode) {
            long x = asLongNode.execute(frame, inliningTarget, xObj);
            if (x < 0) {
                throw raiseNode.raise(inliningTarget, OverflowError, ErrorMessages.CANNOT_CONVERT_NEGATIVE_VALUE_TO_UNSIGNED_INT);
            }
            if (x > 0xFFFFFFFFL) {
                throw raiseNode.raise(inliningTarget, OverflowError, ErrorMessages.INT_LATGER_THAN_32_BITS);
            }
            int i = (int) x;
            if (ByteOrder.nativeOrder() == ByteOrder.LITTLE_ENDIAN) {
                i = Integer.reverseBytes(i);
            }
            return Integer.toUnsignedLong(i);
        }
    }
}
