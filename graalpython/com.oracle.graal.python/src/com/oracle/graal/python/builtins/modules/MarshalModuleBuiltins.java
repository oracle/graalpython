/*
 * Copyright (c) 2024, 2026, Oracle and/or its affiliates.
 * Copyright (c) 2013, Regents of the University of California
 *
 * All rights reserved.
 *
 * Redistribution and use in source and binary forms, with or without modification, are
 * permitted provided that the following conditions are met:
 *
 * 1. Redistributions of source code must retain the above copyright notice, this list of
 * conditions and the following disclaimer.
 * 2. Redistributions in binary form must reproduce the above copyright notice, this list of
 * conditions and the following disclaimer in the documentation and/or other materials provided
 * with the distribution.
 *
 * THIS SOFTWARE IS PROVIDED BY THE COPYRIGHT HOLDERS AND CONTRIBUTORS "AS IS" AND ANY EXPRESS
 * OR IMPLIED WARRANTIES, INCLUDING, BUT NOT LIMITED TO, THE IMPLIED WARRANTIES OF
 * MERCHANTABILITY AND FITNESS FOR A PARTICULAR PURPOSE ARE DISCLAIMED. IN NO EVENT SHALL THE
 * COPYRIGHT HOLDER OR CONTRIBUTORS BE LIABLE FOR ANY DIRECT, INDIRECT, INCIDENTAL, SPECIAL,
 * EXEMPLARY, OR CONSEQUENTIAL DAMAGES (INCLUDING, BUT NOT LIMITED TO, PROCUREMENT OF SUBSTITUTE
 * GOODS OR SERVICES; LOSS OF USE, DATA, OR PROFITS; OR BUSINESS INTERRUPTION) HOWEVER CAUSED
 * AND ON ANY THEORY OF LIABILITY, WHETHER IN CONTRACT, STRICT LIABILITY, OR TORT (INCLUDING
 * NEGLIGENCE OR OTHERWISE) ARISING IN ANY WAY OUT OF THE USE OF THIS SOFTWARE, EVEN IF ADVISED
 * OF THE POSSIBILITY OF SUCH DAMAGE.
 */
package com.oracle.graal.python.builtins.modules;

import static com.oracle.graal.python.PythonLanguage.MAGIC_NUMBER_BYTES;
import static com.oracle.graal.python.builtins.PythonBuiltinClassType.SystemError;
import static com.oracle.graal.python.builtins.PythonBuiltinClassType.ValueError;
import static com.oracle.graal.python.builtins.modules.io.IONodes.T_READ;
import static com.oracle.graal.python.builtins.modules.io.IONodes.T_READINTO;
import static com.oracle.graal.python.builtins.modules.io.IONodes.T_WRITE;
import static com.oracle.graal.python.nodes.StringLiterals.T_VERSION;
import static com.oracle.graal.python.nodes.bytecode_dsl.BytecodeDSLCodeUnit.INITIAL_BYTECODE_CONFIG;
import static com.oracle.graal.python.nodes.truffle.TruffleStringMigrationHelpers.isJavaString;
import static com.oracle.graal.python.util.PythonUtils.ARRAY_ACCESSOR_LE;
import static com.oracle.graal.python.util.PythonUtils.EMPTY_BOOLEAN_ARRAY;
import static com.oracle.graal.python.util.PythonUtils.EMPTY_DOUBLE_ARRAY;
import static com.oracle.graal.python.util.PythonUtils.EMPTY_INT_ARRAY;
import static com.oracle.graal.python.util.PythonUtils.EMPTY_LONG_ARRAY;
import static com.oracle.graal.python.util.PythonUtils.EMPTY_OBJECT_ARRAY;
import static com.oracle.graal.python.util.PythonUtils.EMPTY_SHORT_ARRAY;
import static com.oracle.graal.python.util.PythonUtils.EMPTY_TRUFFLESTRING_ARRAY;
import static com.oracle.graal.python.util.PythonUtils.TS_ENCODING;

import java.io.ByteArrayOutputStream;
import java.io.DataInput;
import java.io.DataInputStream;
import java.io.DataOutput;
import java.io.DataOutputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.math.BigInteger;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.channels.SeekableByteChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Set;
import java.util.function.Function;

import org.graalvm.polyglot.SandboxPolicy;

import com.oracle.graal.python.PythonLanguage;
import com.oracle.graal.python.annotations.ArgumentClinic;
import com.oracle.graal.python.annotations.ArgumentClinic.ClinicConversion;
import com.oracle.graal.python.annotations.Builtin;
import com.oracle.graal.python.builtins.CoreFunctions;
import com.oracle.graal.python.builtins.Python3Core;
import com.oracle.graal.python.builtins.PythonBuiltinClassType;
import com.oracle.graal.python.builtins.PythonBuiltins;
import com.oracle.graal.python.builtins.modules.MarshalModuleBuiltinsClinicProviders.DumpNodeClinicProviderGen;
import com.oracle.graal.python.builtins.modules.MarshalModuleBuiltinsClinicProviders.DumpsNodeClinicProviderGen;
import com.oracle.graal.python.builtins.objects.PNone;
import com.oracle.graal.python.builtins.objects.buffer.PythonBufferAccessLibrary;
import com.oracle.graal.python.builtins.objects.bytes.PByteArray;
import com.oracle.graal.python.builtins.objects.code.PCode;
import com.oracle.graal.python.builtins.objects.common.EconomicMapStorage;
import com.oracle.graal.python.builtins.objects.common.HashingStorage;
import com.oracle.graal.python.builtins.objects.common.HashingStorageNodes.HashingStorageGetIterator;
import com.oracle.graal.python.builtins.objects.common.HashingStorageNodes.HashingStorageIterator;
import com.oracle.graal.python.builtins.objects.common.HashingStorageNodes.HashingStorageIteratorKey;
import com.oracle.graal.python.builtins.objects.common.HashingStorageNodes.HashingStorageIteratorNext;
import com.oracle.graal.python.builtins.objects.common.HashingStorageNodes.HashingStorageIteratorValue;
import com.oracle.graal.python.builtins.objects.common.HashingStorageNodes.HashingStorageLen;
import com.oracle.graal.python.builtins.objects.common.HashingStorageNodes.HashingStorageSetItem;
import com.oracle.graal.python.builtins.objects.common.SequenceNodes;
import com.oracle.graal.python.builtins.objects.common.SequenceNodes.GetObjectArrayNode;
import com.oracle.graal.python.builtins.objects.common.SequenceStorageNodes.GetInternalObjectArrayNode;
import com.oracle.graal.python.builtins.objects.complex.PComplex;
import com.oracle.graal.python.builtins.objects.dict.PDict;
import com.oracle.graal.python.builtins.objects.ellipsis.PEllipsis;
import com.oracle.graal.python.builtins.objects.floats.PFloat;
import com.oracle.graal.python.builtins.objects.function.PKeyword;
import com.oracle.graal.python.builtins.objects.ints.PInt;
import com.oracle.graal.python.builtins.objects.set.PBaseSet;
import com.oracle.graal.python.builtins.objects.str.PString;
import com.oracle.graal.python.builtins.objects.str.StringNodes.IsInternedStringNode;
import com.oracle.graal.python.builtins.objects.type.TypeNodes.IsSameTypeNode;
import com.oracle.graal.python.lib.PyBufferRelease;
import com.oracle.graal.python.lib.PyComplexCheckExactNode;
import com.oracle.graal.python.lib.PyDictCheckExactNode;
import com.oracle.graal.python.lib.PyFloatCheckExactNode;
import com.oracle.graal.python.lib.PyFrozenSetCheckExactNode;
import com.oracle.graal.python.lib.PyListCheckExactNode;
import com.oracle.graal.python.lib.PyLongCheckExactNode;
import com.oracle.graal.python.lib.PyNumberAsSizeNode;
import com.oracle.graal.python.lib.PyObjectCallMethodObjArgs;
import com.oracle.graal.python.lib.PyObjectCheckBuffer;
import com.oracle.graal.python.lib.PyObjectGetBuffer;
import com.oracle.graal.python.lib.PySetCheckExactNode;
import com.oracle.graal.python.lib.PyTupleCheckExactNode;
import com.oracle.graal.python.lib.PyUnicodeCheckExactNode;
import com.oracle.graal.python.nodes.ErrorMessages;
import com.oracle.graal.python.nodes.PRaiseNode;
import com.oracle.graal.python.nodes.StringLiterals;
import com.oracle.graal.python.nodes.bytecode_dsl.BytecodeDSLCodeUnit;
import com.oracle.graal.python.nodes.bytecode_dsl.BytecodeDSLCodeUnit.BytecodeSupplier.SerializedBytecode;
import com.oracle.graal.python.nodes.bytecode_dsl.PBytecodeDSLRootNode;
import com.oracle.graal.python.nodes.bytecode_dsl.PBytecodeDSLRootNodeGen;
import com.oracle.graal.python.nodes.call.special.LookupAndCallBinaryNode;
import com.oracle.graal.python.nodes.function.PythonBuiltinBaseNode;
import com.oracle.graal.python.nodes.function.builtins.PythonBinaryClinicBuiltinNode;
import com.oracle.graal.python.nodes.function.builtins.PythonQuaternaryClinicBuiltinNode;
import com.oracle.graal.python.nodes.function.builtins.PythonTernaryClinicBuiltinNode;
import com.oracle.graal.python.nodes.function.builtins.clinic.ArgumentClinicProvider;
import com.oracle.graal.python.runtime.ExecutionContext.BoundaryCallContext;
import com.oracle.graal.python.runtime.IndirectCallData.BoundaryCallData;
import com.oracle.graal.python.runtime.PythonContext;
import com.oracle.graal.python.runtime.PythonOptions;
import com.oracle.graal.python.runtime.object.PFactory;
import com.oracle.graal.python.runtime.sequence.storage.ByteSequenceStorage;
import com.oracle.graal.python.runtime.sequence.storage.SequenceStorage;
import com.oracle.graal.python.util.PythonUtils;
import com.oracle.truffle.api.CallTarget;
import com.oracle.truffle.api.CompilerAsserts;
import com.oracle.truffle.api.CompilerDirectives;
import com.oracle.truffle.api.CompilerDirectives.TruffleBoundary;
import com.oracle.truffle.api.RootCallTarget;
import com.oracle.truffle.api.TruffleFile;
import com.oracle.truffle.api.bytecode.BytecodeConfig;
import com.oracle.truffle.api.bytecode.BytecodeRootNodes;
import com.oracle.truffle.api.bytecode.serialization.ByteBufferDataInput;
import com.oracle.truffle.api.bytecode.serialization.BytecodeDeserializer;
import com.oracle.truffle.api.bytecode.serialization.BytecodeSerializer;
import com.oracle.truffle.api.bytecode.serialization.SerializationUtils;
import com.oracle.truffle.api.dsl.Bind;
import com.oracle.truffle.api.dsl.Cached;
import com.oracle.truffle.api.dsl.GenerateNodeFactory;
import com.oracle.truffle.api.dsl.NeverDefault;
import com.oracle.truffle.api.dsl.NodeFactory;
import com.oracle.truffle.api.dsl.Specialization;
import com.oracle.truffle.api.frame.VirtualFrame;
import com.oracle.truffle.api.library.CachedLibrary;
import com.oracle.truffle.api.nodes.Node;
import com.oracle.truffle.api.source.Source;
import com.oracle.truffle.api.strings.InternalByteArray;
import com.oracle.truffle.api.strings.TranscodingErrorHandler;
import com.oracle.truffle.api.strings.TruffleString;
import com.oracle.truffle.api.strings.TruffleString.Encoding;

@CoreFunctions(defineModule = "marshal")
public final class MarshalModuleBuiltins extends PythonBuiltins {
    static final int CURRENT_VERSION = 5;

    @Override
    protected List<? extends NodeFactory<? extends PythonBuiltinBaseNode>> getNodeFactories() {
        return MarshalModuleBuiltinsFactory.getFactories();
    }

    @Override
    public void initialize(Python3Core core) {
        super.initialize(core);
        addBuiltinConstant(T_VERSION, CURRENT_VERSION);
    }

    @Builtin(name = "dump", minNumOfPositionalArgs = 2, numOfPositionalOnlyArgs = 3, parameterNames = {"value", "file", "version"}, keywordOnlyNames = "allow_code")
    @ArgumentClinic(name = "version", defaultValue = "CURRENT_VERSION", conversion = ClinicConversion.Int)
    @ArgumentClinic(name = "allow_code", defaultValue = "true", conversion = ClinicConversion.Boolean)
    @GenerateNodeFactory
    abstract static class DumpNode extends PythonQuaternaryClinicBuiltinNode {
        @Override
        protected ArgumentClinicProvider getArgumentClinic() {
            return DumpNodeClinicProviderGen.INSTANCE;
        }

        @Specialization
        static Object doit(VirtualFrame frame, Object value, Object file, int version, boolean allowCode,
                        @Bind Node inliningTarget,
                        @Bind PythonContext context,
                        @Cached("createFor($node)") BoundaryCallData boundaryCallData,
                        @Cached PyObjectCallMethodObjArgs callMethod,
                        @Cached PRaiseNode raiseNode) {
            PythonLanguage language = context.getLanguage(inliningTarget);
            PythonContext.PythonThreadState threadState = context.getThreadState(language);
            Object savedState = BoundaryCallContext.enter(frame, threadState, boundaryCallData);
            byte[] data;
            try {
                data = Marshal.dump(language, value, version, allowCode);
            } catch (IOException e) {
                throw CompilerDirectives.shouldNotReachHere(e);
            } catch (Marshal.MarshalError me) {
                throw raiseNode.raise(inliningTarget, me.type, me.message, me.arguments);
            } finally {
                BoundaryCallContext.exit(frame, threadState, savedState);
            }
            return callMethod.execute(frame, inliningTarget, file, T_WRITE, PFactory.createBytes(language, data));
        }
    }

    @Builtin(name = "dumps", minNumOfPositionalArgs = 1, numOfPositionalOnlyArgs = 2, parameterNames = {"value", "version"}, keywordOnlyNames = "allow_code")
    @ArgumentClinic(name = "version", defaultValue = "CURRENT_VERSION", conversion = ClinicConversion.Int)
    @ArgumentClinic(name = "allow_code", defaultValue = "true", conversion = ClinicConversion.Boolean)
    @GenerateNodeFactory
    abstract static class DumpsNode extends PythonTernaryClinicBuiltinNode {
        @Override
        protected ArgumentClinicProvider getArgumentClinic() {
            return DumpsNodeClinicProviderGen.INSTANCE;
        }

        @Specialization
        static Object doit(VirtualFrame frame, Object value, int version, boolean allowCode,
                        @Bind Node inliningTarget,
                        @Bind PythonContext context,
                        @Cached("createFor($node)") BoundaryCallData boundaryCallData,
                        @Cached PRaiseNode raiseNode) {
            PythonLanguage language = context.getLanguage(inliningTarget);
            PythonContext.PythonThreadState threadState = context.getThreadState(language);
            Object savedState = BoundaryCallContext.enter(frame, threadState, boundaryCallData);
            try {
                return PFactory.createBytes(language, Marshal.dump(language, value, version, allowCode));
            } catch (IOException e) {
                throw CompilerDirectives.shouldNotReachHere(e);
            } catch (Marshal.MarshalError me) {
                throw raiseNode.raise(inliningTarget, me.type, me.message, me.arguments);
            } finally {
                BoundaryCallContext.exit(frame, threadState, savedState);
            }
        }
    }

    @Builtin(name = "load", minNumOfPositionalArgs = 1, numOfPositionalOnlyArgs = 1, parameterNames = "file", keywordOnlyNames = "allow_code")
    @ArgumentClinic(name = "allow_code", defaultValue = "true", conversion = ClinicConversion.Boolean)
    @GenerateNodeFactory
    abstract static class LoadNode extends PythonBinaryClinicBuiltinNode {
        @Override
        protected ArgumentClinicProvider getArgumentClinic() {
            return MarshalModuleBuiltinsClinicProviders.LoadNodeClinicProviderGen.INSTANCE;
        }

        @NeverDefault
        protected static LookupAndCallBinaryNode createCallReadNode() {
            return LookupAndCallBinaryNode.create(T_READ);
        }

        @Specialization
        static Object doit(VirtualFrame frame, Object file, boolean allowCode,
                        @Bind Node inliningTarget,
                        @Bind PythonContext context,
                        @Cached("createCallReadNode()") LookupAndCallBinaryNode callNode,
                        @Cached PyObjectCheckBuffer checkBufferNode,
                        @Cached PRaiseNode raiseNode) {
            PythonLanguage language = context.getLanguage(inliningTarget);
            Object buffer = callNode.executeObject(frame, file, 0);
            if (!checkBufferNode.execute(buffer)) {
                throw raiseNode.raise(inliningTarget, PythonBuiltinClassType.TypeError, ErrorMessages.READ_RETURNED_NOT_BYTES, buffer);
            }
            try {
                return Marshal.loadFile(language, file, allowCode);
            } catch (NumberFormatException e) {
                throw raiseNode.raise(inliningTarget, ValueError, ErrorMessages.BAD_MARSHAL_DATA_S, e.getMessage());
            } catch (Marshal.MarshalError me) {
                throw raiseNode.raise(inliningTarget, me.type, me.message, me.arguments);
            }
        }
    }

    @Builtin(name = "loads", minNumOfPositionalArgs = 1, numOfPositionalOnlyArgs = 1, parameterNames = {"bytes"}, keywordOnlyNames = "allow_code")
    @ArgumentClinic(name = "bytes", conversion = ClinicConversion.ReadableBuffer)
    @ArgumentClinic(name = "allow_code", defaultValue = "true", conversion = ClinicConversion.Boolean)
    @GenerateNodeFactory
    abstract static class LoadsNode extends PythonBinaryClinicBuiltinNode {

        @Specialization
        static Object doit(VirtualFrame frame, Object buffer, boolean allowCode,
                        @Bind Node inliningTarget,
                        @Bind PythonContext context,
                        @CachedLibrary(limit = "3") PythonBufferAccessLibrary bufferLib,
                        @Cached PRaiseNode raiseNode,
                        @Cached PyBufferRelease releaseBuffer) {
            PythonLanguage language = context.getLanguage(inliningTarget);
            try {
                byte[] bytes = bufferLib.getInternalOrCopiedByteArray(buffer);
                int length = bufferLib.getBufferLength(buffer);
                long cacheKey = 0;
                if (!language.isSingleContext()) {
                    cacheKey = language.cacheKeyForBytecode(bytes, length);
                }
                return Marshal.load(language, bytes, length, cacheKey, allowCode);
            } catch (NumberFormatException e) {
                throw raiseNode.raise(inliningTarget, ValueError, ErrorMessages.BAD_MARSHAL_DATA_S, e.getMessage());
            } catch (Marshal.MarshalError me) {
                throw raiseNode.raise(inliningTarget, me.type, me.message, me.arguments);
            } finally {
                releaseBuffer.execute(frame, buffer);
            }
        }

        @Override
        protected ArgumentClinicProvider getArgumentClinic() {
            return MarshalModuleBuiltinsClinicProviders.LoadsNodeClinicProviderGen.INSTANCE;
        }

    }

    public static final class Marshal {
        private static final char TYPE_NULL = '0';
        private static final char TYPE_NONE = 'N';
        private static final char TYPE_NOVALUE = 'n';
        private static final char TYPE_FALSE = 'F';
        private static final char TYPE_TRUE = 'T';
        private static final char TYPE_STOPITER = 'S';
        private static final char TYPE_ELLIPSIS = '.';
        private static final char TYPE_INT = 'i';
        private static final char TYPE_INT64 = 'I'; // just for backward compatibility with CPython
        private static final char TYPE_FLOAT = 'f';
        private static final char TYPE_BINARY_FLOAT = 'g';
        private static final char TYPE_COMPLEX = 'x';
        private static final char TYPE_BINARY_COMPLEX = 'y';
        private static final char TYPE_LONG = 'l';
        private static final char TYPE_STRING = 's';
        private static final char TYPE_INTERNED = 't';
        private static final char TYPE_REF = 'r';
        private static final char TYPE_TUPLE = '(';
        private static final char TYPE_LIST = '[';
        private static final char TYPE_DICT = '{';
        private static final char TYPE_UNICODE = 'u';
        private static final char TYPE_UNKNOWN = '?';
        private static final char TYPE_SET = '<';
        private static final char TYPE_FROZENSET = '>';
        private static final char FLAG_REF = 0x80;
        private static final char TYPE_ASCII = 'a';
        private static final char TYPE_ASCII_INTERNED = 'A';
        private static final char TYPE_SMALL_TUPLE = ')';
        private static final char TYPE_SHORT_ASCII = 'z';
        private static final char TYPE_SHORT_ASCII_INTERNED = 'Z';

        // Following types are GraalPython-specific for serializing our code objects that may use
        // plain Java objects
        private static final char TYPE_GRAALPYTHON_CODE = 'C';
        private static final char TYPE_GRAALPYTHON_CODE_UNIT = 'U';
        private static final char TYPE_BIG_INTEGER = 'B';
        private static final char TYPE_ARRAY = ']';
        // These are constants that show up in the Bytecode DSL interpreter.
        private static final char TYPE_GRAALPYTHON_DSL_CODE_UNIT = 'D';
        private static final char TYPE_DSL_SOURCE = '$';
        private static final char TYPE_DSL_EMPTY_KEYWORDS = 'k';

        private static final char ARRAY_TYPE_OBJECT = 'o';
        private static final char ARRAY_TYPE_INT = 'i';
        private static final char ARRAY_TYPE_LONG = 'l';
        private static final char ARRAY_TYPE_DOUBLE = 'd';
        private static final char ARRAY_TYPE_BYTE = 'b';
        private static final char ARRAY_TYPE_BOOLEAN = 'B';
        private static final char ARRAY_TYPE_SHORT = 's';
        private static final char ARRAY_TYPE_STRING = 'S';
        private static final int MAX_MARSHAL_STACK_DEPTH = 201;

        // CPython enforces 15bits per digit when reading/writing large integers for portability
        private static final int MARSHAL_SHIFT = 15;
        private static final BigInteger MARSHAL_BASE = BigInteger.valueOf(1 << MARSHAL_SHIFT);

        /**
         * This class exists to throw errors out of the (un)marshalling code, without having to
         * construct Python exceptions (yet). Since the (un)marshalling code does not have nodes or
         * frames ready, callers are responsible for catching the MarshalError and translating it
         * into a PException so that the python level exception has the correct context and
         * traceback.
         */
        static final class MarshalError extends RuntimeException {
            static final long serialVersionUID = 5323687983726237118L;

            final PythonBuiltinClassType type;
            final transient TruffleString message;
            final transient Object[] arguments;

            MarshalError(PythonBuiltinClassType type, TruffleString message, Object... arguments) {
                super(null, null);
                this.type = type;
                this.message = message;
                this.arguments = arguments;
            }

            @SuppressWarnings("sync-override")
            @Override
            public final Throwable fillInStackTrace() {
                return this;
            }
        }

        @TruffleBoundary
        static byte[] dump(PythonLanguage language, Object value, int version, boolean allowCode) throws IOException, MarshalError {
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            Marshal outMarshal = new Marshal(language, version, new DataOutputStream(bytes), allowCode);
            outMarshal.writeObject(value);
            return bytes.toByteArray();
        }

        @TruffleBoundary
        static Object load(PythonLanguage language, byte[] ary, int length, long cacheKey) throws NumberFormatException, MarshalError {
            return load(language, ary, length, cacheKey, true);
        }

        @TruffleBoundary
        static Object load(PythonLanguage language, byte[] ary, int length, long cacheKey, boolean allowCode) throws NumberFormatException, MarshalError {
            Marshal inMarshal = new Marshal(language, ary, length, cacheKey, allowCode);
            Object result = inMarshal.readObject();
            if (result == null) {
                throw new MarshalError(PythonBuiltinClassType.TypeError, ErrorMessages.BAD_MARSHAL_DATA_NULL);
            }
            return result;
        }

        @TruffleBoundary
        static Object loadFile(PythonLanguage language, Object file, boolean allowCode) throws NumberFormatException, MarshalError {
            Marshal inMarshal = new Marshal(language, new DataInputStream(new FileLikeInputStream(file)), null, allowCode);
            Object result = inMarshal.readObject();
            if (result == null) {
                throw new MarshalError(PythonBuiltinClassType.TypeError, ErrorMessages.BAD_MARSHAL_DATA_NULL);
            }
            return result;
        }

        /**
         * This is for making the Marshal object simpler. This stream implements the logic of
         * Python's r_string function in marshal.c when p->readable is set, i.e., it uses readinto
         * to read enough bytes into a buffer.
         */
        static final class FileLikeInputStream extends InputStream {
            private final Object fileLike;
            private final PyNumberAsSizeNode asSize;
            private final PByteArray buffer;
            private final ByteSequenceStorage singleByteStore;

            FileLikeInputStream(Object fileLike) {
                this.fileLike = fileLike;
                this.asSize = PyNumberAsSizeNode.getUncached();
                this.singleByteStore = new ByteSequenceStorage(new byte[1]);
                this.buffer = PFactory.createByteArray(PythonLanguage.get(null), singleByteStore);
            }

            @Override
            public int read() {
                Object readIntoResult = PyObjectCallMethodObjArgs.executeUncached(fileLike, T_READINTO, buffer);
                int numRead = asSize.executeExact(null, readIntoResult, ValueError);
                if (numRead > 1) {
                    throw new MarshalError(ValueError, ErrorMessages.S_RETURNED_TOO_MUCH_DATA, "read()", 1, numRead);
                }
                return singleByteStore.getIntItemNormalized(0);
            }

            @Override
            public int read(byte[] b, int off, int len) {
                assert off == 0;
                ByteSequenceStorage tempStore = new ByteSequenceStorage(b, len);
                buffer.setSequenceStorage(tempStore);
                try {
                    Object readIntoResult = PyObjectCallMethodObjArgs.executeUncached(fileLike, T_READINTO, buffer);
                    int numRead = asSize.executeExact(null, readIntoResult, ValueError);
                    if (numRead > len) {
                        throw new MarshalError(ValueError, ErrorMessages.S_RETURNED_TOO_MUCH_DATA, "read()", 1, numRead);
                    }
                    return numRead;
                } finally {
                    buffer.setSequenceStorage(singleByteStore);
                }
            }
        }

        private final PythonLanguage language;
        final HashMap<Object, Integer> refMap;
        final ArrayList<Object> refList;
        final DataOutput out;
        final DataInput in;
        final int version;
        final boolean allowCode;
        int depth = 0;
        long cacheKey;
        TruffleFile bytecodeFile;
        SourceReference sourceReference;

        /*
         * A DSL node needs access to its Source during deserialization, but we do not wish to
         * actually encode it in the serialized representation. Instead, we supply a Source to the
         * Marshal object and return it when the source is needed.
         */
        Source source = null;

        /**
         * Constructor for a Marshal instance that writes output.
         */
        Marshal(PythonLanguage language, int version, DataOutput out, boolean allowCode) {
            this.language = language;
            this.version = version;
            this.allowCode = allowCode;
            this.out = out;
            this.refMap = new HashMap<>();
            this.in = null;
            this.refList = null;
        }

        Marshal(PythonLanguage language, byte[] in, int length, long cacheKey, boolean allowCode) {
            this(language, in, length, cacheKey, allowCode, null);
        }

        Marshal(PythonLanguage language, byte[] in, int length, long cacheKey, boolean allowCode, TruffleFile bytecodeFile) {
            this(language, SerializationUtils.createByteBufferDataInput(ByteBuffer.wrap(in, 0, length)), bytecodeFile, allowCode);
            this.cacheKey = cacheKey;
        }

        /**
         * Constructor for a Marshal instance that reads input.
         */
        Marshal(PythonLanguage language, DataInput in, TruffleFile bytecodeFile, boolean allowCode) {
            this.language = language;
            this.in = in;
            this.refList = new ArrayList<>();
            this.version = -1;
            this.allowCode = allowCode;
            this.out = null;
            this.refMap = null;
            this.bytecodeFile = bytecodeFile;
        }

        private void writeByte(int v) {
            try {
                out.write(v);
            } catch (IOException e) {
                // The underlying output streams we use should not throw IOExceptions.
                throw CompilerDirectives.shouldNotReachHere();
            }
        }

        private void writeBytes(byte[] b, int off, int len) {
            try {
                out.write(b, off, len);
            } catch (IOException e) {
                // The underlying output streams we use should not throw IOExceptions.
                throw CompilerDirectives.shouldNotReachHere();
            }
        }

        private int readByte() {
            int nextByte;
            try {
                nextByte = in.readUnsignedByte();
            } catch (EOFException e) {
                throw new MarshalError(PythonBuiltinClassType.EOFError, ErrorMessages.BAD_MARSHAL_DATA_EOF);
            } catch (IOException e) {
                throw CompilerDirectives.shouldNotReachHere();
            }
            return nextByte;
        }

        private void writeSize(int sz) {
            writeInt(sz);
        }

        private int readByteSize() {
            return checkSize(readByte());
        }

        private int readSize() {
            return checkSize(readInt());
        }

        private static int checkSize(int sz) {
            if (sz < 0) {
                throw new MarshalError(PythonBuiltinClassType.EOFError, ErrorMessages.BAD_MARSHAL_DATA_S, "size out of range");
            }
            return sz;
        }

        private void writeBytes(byte[] bytes) throws IOException {
            writeSize(bytes.length);
            out.write(bytes);
        }

        private byte[] readNBytes(int sz) {
            if (sz == 0) {
                return PythonUtils.EMPTY_BYTE_ARRAY;
            } else {
                return readNBytes(sz, new byte[sz]);
            }
        }

        private byte[] readNBytes(int sz, byte[] output) {
            if (sz == 0) {
                return output;
            }
            try {
                in.readFully(output, 0, sz);
            } catch (EOFException e) {
                throw new MarshalError(PythonBuiltinClassType.EOFError, ErrorMessages.BAD_MARSHAL_DATA_EOF);
            } catch (IOException e) {
                throw CompilerDirectives.shouldNotReachHere();
            }
            return output;
        }

        private byte[] readBytes() {
            int sz = readSize();
            return readNBytes(sz, new byte[sz]);
        }

        private void writeInt(int v) {
            try {
                out.writeInt(Integer.reverseBytes(v));
            } catch (IOException e) {
                throw CompilerDirectives.shouldNotReachHere();
            }
        }

        private void writeShort(short v) {
            try {
                out.writeShort(Short.reverseBytes(v));
            } catch (IOException e) {
                throw CompilerDirectives.shouldNotReachHere();
            }
        }

        private int readInt() {
            try {
                int val = in.readInt();
                return ByteOrder.nativeOrder() == ByteOrder.LITTLE_ENDIAN ? Integer.reverseBytes(val) : val;
            } catch (EOFException e) {
                throw new MarshalError(PythonBuiltinClassType.EOFError, ErrorMessages.BAD_MARSHAL_DATA_EOF);
            } catch (IOException e) {
                throw CompilerDirectives.shouldNotReachHere();
            }
        }

        private short readShort() {
            try {
                short val = in.readShort();
                return ByteOrder.nativeOrder() == ByteOrder.LITTLE_ENDIAN ? Short.reverseBytes(val) : val;
            } catch (EOFException e) {
                throw new MarshalError(PythonBuiltinClassType.EOFError, ErrorMessages.BAD_MARSHAL_DATA_EOF);
            } catch (IOException e) {
                throw CompilerDirectives.shouldNotReachHere();
            }
        }

        private void writeLong(long v) {
            try {
                out.writeLong(Long.reverseBytes(v));
            } catch (IOException e) {
                throw CompilerDirectives.shouldNotReachHere();
            }
        }

        private long readLong() {
            try {
                long val = in.readLong();
                return ByteOrder.nativeOrder() == ByteOrder.LITTLE_ENDIAN ? Long.reverseBytes(val) : val;
            } catch (EOFException e) {
                throw new MarshalError(PythonBuiltinClassType.EOFError, ErrorMessages.BAD_MARSHAL_DATA_EOF);
            } catch (IOException e) {
                throw CompilerDirectives.shouldNotReachHere();
            }
        }

        private void writeBigInteger(BigInteger v) {
            // for compatibility with cpython, we store the number in base 2**15
            BigInteger[] divRem;
            ArrayList<Integer> digits = new ArrayList<>();
            BigInteger quotient = v.abs();
            do {
                divRem = quotient.divideAndRemainder(MARSHAL_BASE);
                quotient = divRem[0];
                digits.add(divRem[1].intValue());
            } while (quotient.signum() != 0);
            int sz = digits.size();
            if (v.signum() < 0) {
                writeSize(-sz);
            } else {
                writeSize(sz);
            }
            for (int digit : digits) {
                for (int i = 0; i < Short.SIZE; i += Byte.SIZE) {
                    writeByte((digit >> i) & 0xff);
                }
            }
        }

        private BigInteger readBigInteger() {
            boolean negative;
            // size is in shorts
            int sz = readInt();
            if (sz < 0) {
                negative = true;
                sz = -sz;
            } else {
                negative = false;
            }

            int digit = readShort();
            BigInteger result = BigInteger.valueOf(digit);
            for (int i = 1; i < sz; i++) {
                digit = readShort();
                result = result.add(BigInteger.valueOf(digit).multiply(MARSHAL_BASE.pow(i)));
            }
            if (negative) {
                return result.negate();
            } else {
                return result;
            }
        }

        private void writeDouble(double v) {
            writeLong(Double.doubleToLongBits(v));
        }

        private double readDouble() {
            return Double.longBitsToDouble(readLong());
        }

        private void writeDoubleString(double v) throws IOException {
            writeShortString(Double.toString(v));
        }

        private double readDoubleString() throws NumberFormatException {
            return Double.parseDouble(readShortString().toJavaStringUncached());
        }

        private void writeReferenceOrComplexObject(Object v) {
            Integer reference = null;
            if (version < 3 || (reference = refMap.get(v)) == null) {
                int flag = 0;
                if (version >= 3) {
                    flag = FLAG_REF;
                    refMap.put(v, refMap.size());
                }
                writeComplexObject(v, flag);
            } else if (reference != null) {
                writeByte(TYPE_REF);
                writeInt(reference);
            }
        }

        private Object readReference() {
            int n = readInt();
            if (n < 0 || n >= refList.size()) {
                throw new MarshalError(ValueError, ErrorMessages.BAD_MARSHAL_DATA);
            }
            Object o = refList.get(n);
            assert o != null;
            return o;
        }

        private void writeObject(Object v) throws IOException {
            depth++;

            if (depth >= MAX_MARSHAL_STACK_DEPTH) {
                throw new MarshalError(ValueError, ErrorMessages.MAX_MARSHAL_STACK_DEPTH);
            }

            // see CPython's w_object
            if (v == null) {
                writeNull();
            } else if (v == PNone.NONE) {
                writeByte(TYPE_NONE);
            } else if (v == PNone.NO_VALUE) {
                writeByte(TYPE_NOVALUE);
            } else if (IsSameTypeNode.executeUncached(v, PythonBuiltinClassType.StopIteration)) {
                writeByte(TYPE_STOPITER);
            } else if (v == PEllipsis.INSTANCE) {
                writeByte(TYPE_ELLIPSIS);
            } else if (v == Boolean.TRUE || v instanceof PInt i && i.getPythonClass() == PythonBuiltinClassType.Boolean && i.isOne()) {
                writeByte(TYPE_TRUE);
            } else if (v == Boolean.FALSE || v instanceof PInt i && i.getPythonClass() == PythonBuiltinClassType.Boolean && i.isZero()) {
                writeByte(TYPE_FALSE);
            } else if (v instanceof Integer) {
                writeByte(TYPE_INT);
                writeInt((Integer) v);
            } else if (v instanceof Long) {
                writeByte(TYPE_INT64);
                writeLong((Long) v);
            } else if (v instanceof Double) {
                if (version > 1) {
                    writeByte(TYPE_BINARY_FLOAT);
                    writeDouble((Double) v);
                } else {
                    writeByte(TYPE_FLOAT);
                    writeDoubleString((Double) v);
                }
            } else if (v instanceof BigInteger) {
                writeByte(TYPE_BIG_INTEGER);
                writeBigInteger((BigInteger) v);
            } else {
                writeReferenceOrComplexObject(v);
            }

            depth--;
        }

        private void writeNull() {
            writeByte(TYPE_NULL);
        }

        private void writeComplexObject(Object v, int flag) {
            try {
                if (PyLongCheckExactNode.executeUncached(v)) {
                    BigInteger bigInt = ((PInt) v).getValue();
                    if (bigInt.signum() == 0) {
                        // we don't handle ZERO in read/writeBigInteger
                        writeByte(TYPE_INT | flag);
                        writeInt(0);
                    } else {
                        // other cases are fine to not narrow here
                        writeByte(TYPE_LONG | flag);
                        writeBigInteger(((PInt) v).getValue());
                    }
                } else if (PyFloatCheckExactNode.executeUncached(v)) {
                    if (version > 1) {
                        writeByte(TYPE_BINARY_FLOAT | flag);
                        writeDouble(((PFloat) v).getValue());
                    } else {
                        writeByte(TYPE_FLOAT | flag);
                        writeDoubleString(((PFloat) v).getValue());
                    }
                } else if (PyComplexCheckExactNode.executeUncached(v)) {
                    if (version > 1) {
                        writeByte(TYPE_BINARY_COMPLEX | flag);
                        writeDouble(((PComplex) v).getReal());
                        writeDouble(((PComplex) v).getImag());
                    } else {
                        writeByte(TYPE_COMPLEX | flag);
                        writeDoubleString(((PComplex) v).getReal());
                        writeDoubleString(((PComplex) v).getImag());
                    }
                } else if (isJavaString(v)) {
                    writeByte(TYPE_UNICODE | flag);
                    writeString(TruffleString.fromJavaStringUncached((String) v, TS_ENCODING));
                } else if (PyUnicodeCheckExactNode.executeUncached(v)) {
                    if (version >= 3 && IsInternedStringNode.executeUncached(v)) {
                        writeByte(TYPE_INTERNED | flag);
                    } else {
                        writeByte(TYPE_UNICODE | flag);
                    }
                    if (v instanceof PString pstring) {
                        writeString(pstring.getValueUncached());
                    } else {
                        writeString((TruffleString) v);
                    }
                } else if (PyTupleCheckExactNode.executeUncached(v)) {
                    Object[] items = GetObjectArrayNode.executeUncached(v);
                    if (version >= 4 && items.length < 256) {
                        writeByte(TYPE_SMALL_TUPLE | flag);
                        writeByte(items.length);
                    } else {
                        writeByte(TYPE_TUPLE | flag);
                        writeSize(items.length);
                    }
                    for (Object item : items) {
                        writeObject(item);
                    }
                } else if (PyListCheckExactNode.executeUncached(v)) {
                    writeByte(TYPE_LIST | flag);
                    SequenceStorage storage = SequenceNodes.GetSequenceStorageNode.executeUncached(v);
                    Object[] items = GetInternalObjectArrayNode.executeUncached(SequenceNodes.GetSequenceStorageNode.executeUncached(v));
                    writeSize(storage.length());
                    for (int i = 0; i < storage.length(); i++) {
                        writeObject(items[i]);
                    }
                } else if (v instanceof PDict && PyDictCheckExactNode.executeUncached(v)) {
                    HashingStorage dictStorage = ((PDict) v).getDictStorage();
                    // NULL terminated as in CPython
                    writeByte(TYPE_DICT | flag);
                    HashingStorageIterator it = HashingStorageGetIterator.executeUncached(dictStorage);
                    while (HashingStorageIteratorNext.executeUncached(dictStorage, it)) {
                        writeObject(HashingStorageIteratorKey.executeUncached(dictStorage, it));
                        writeObject(HashingStorageIteratorValue.executeUncached(dictStorage, it));
                    }
                    writeNull();
                } else if (v instanceof PBaseSet && (PySetCheckExactNode.executeUncached(v) || PyFrozenSetCheckExactNode.executeUncached(v))) {
                    if (PyFrozenSetCheckExactNode.executeUncached(v)) {
                        writeByte(TYPE_FROZENSET | flag);
                    } else {
                        writeByte(TYPE_SET | flag);
                    }
                    HashingStorage dictStorage = ((PBaseSet) v).getDictStorage();
                    int len = HashingStorageLen.executeUncached(dictStorage);
                    writeSize(len);
                    HashingStorageIterator it = HashingStorageGetIterator.executeUncached(dictStorage);
                    while (HashingStorageIteratorNext.executeUncached(dictStorage, it)) {
                        writeObject(HashingStorageIteratorKey.executeUncached(dictStorage, it));
                    }
                } else if (v instanceof int[]) {
                    writeByte(TYPE_ARRAY | flag);
                    writeByte(ARRAY_TYPE_INT);
                    writeIntArray((int[]) v);
                } else if (v instanceof long[]) {
                    writeByte(TYPE_ARRAY | flag);
                    writeByte(ARRAY_TYPE_LONG);
                    writeLongArray((long[]) v);
                } else if (v instanceof short[]) {
                    writeByte(TYPE_ARRAY | flag);
                    writeByte(ARRAY_TYPE_SHORT);
                    writeShortArray((short[]) v);
                } else if (v instanceof boolean[]) {
                    writeByte(TYPE_ARRAY | flag);
                    writeByte(ARRAY_TYPE_BOOLEAN);
                    writeBooleanArray((boolean[]) v);
                } else if (v instanceof double[]) {
                    writeByte(TYPE_ARRAY | flag);
                    writeByte(ARRAY_TYPE_DOUBLE);
                    writeDoubleArray((double[]) v);
                } else if (v instanceof byte[]) {
                    writeByte(TYPE_ARRAY | flag);
                    writeByte(ARRAY_TYPE_BYTE);
                    writeBytes((byte[]) v);
                } else if (v instanceof TruffleString[]) {
                    writeByte(TYPE_ARRAY | flag);
                    writeByte(ARRAY_TYPE_STRING);
                    writeStringArray((TruffleString[]) v);
                } else if (v instanceof PKeyword[]) {
                    assert v == PKeyword.EMPTY_KEYWORDS;
                    writeByte(TYPE_DSL_EMPTY_KEYWORDS);
                } else if (v instanceof Object[]) {
                    writeByte(TYPE_ARRAY | flag);
                    writeByte(ARRAY_TYPE_OBJECT);
                    writeObjectArray((Object[]) v);
                } else if (v instanceof PCode c) {
                    if (!allowCode) {
                        throw new MarshalError(ValueError, ErrorMessages.MARSHALLING_CODE_OBJECTS_DISALLOWED);
                    }
                    // we always store code objects in our format, CPython will not read our
                    // marshalled data when that contains code objects
                    writeByte(TYPE_GRAALPYTHON_CODE | flag);
                    writeString(c.getFilename());
                    writeInt(c.getFlags());
                    writeCodeUnit(c.getCodeUnit());
                    writeInt(c.getFirstLineNo());
                    byte[] lnotab = c.getLinetable();
                    if (lnotab == null) {
                        lnotab = PythonUtils.EMPTY_BYTE_ARRAY;
                    }
                    writeBytes(lnotab);
                } else if (v instanceof BytecodeDSLCodeUnit) {
                    if (!allowCode) {
                        throw new MarshalError(ValueError, ErrorMessages.MARSHALLING_CODE_OBJECTS_DISALLOWED);
                    }
                    writeByte(TYPE_GRAALPYTHON_DSL_CODE_UNIT | flag);
                    writeBytecodeDSLCodeUnit((BytecodeDSLCodeUnit) v);
                } else if (v instanceof Source s) {
                    writeByte(TYPE_DSL_SOURCE | flag);
                    writeSource(s);
                } else {
                    if (PyObjectCheckBuffer.executeUncached(v)) {
                        writeByte(TYPE_STRING | flag);
                        Object buf = PyObjectGetBuffer.getUncached().executeReadonly(null, v);
                        PythonBufferAccessLibrary accessLib = PythonBufferAccessLibrary.getFactory().getUncached(buf);
                        try {
                            int len = accessLib.getBufferLength(buf);
                            writeSize(len);
                            out.write(accessLib.getInternalOrCopiedByteArray(buf), 0, len);
                        } finally {
                            PyBufferRelease.getUncached().execute(null, buf);
                        }
                    } else {
                        writeByte(TYPE_UNKNOWN);
                        throw new MarshalError(ValueError, ErrorMessages.WAS_NOT_POSSIBLE_TO_MARSHAL_P, v);
                    }
                }
            } catch (IOException e) {
                throw new MarshalError(ValueError, ErrorMessages.WAS_NOT_POSSIBLE_TO_MARSHAL_P, v);
            }
        }

        private void writeObjectArray(Object[] a) throws IOException {
            writeInt(a.length);
            for (int i = 0; i < a.length; i++) {
                writeObject(a[i]);
            }
        }

        private void writeDoubleArray(double[] a) {
            writeInt(a.length);
            for (int i = 0; i < a.length; i++) {
                writeDouble(a[i]);
            }
        }

        private void writeLongArray(long[] a) {
            writeInt(a.length);
            for (int i = 0; i < a.length; i++) {
                writeLong(a[i]);
            }
        }

        private void writeIntArray(int[] a) {
            writeInt(a.length);
            for (int i = 0; i < a.length; i++) {
                writeInt(a[i]);
            }
        }

        private void writeStringArray(TruffleString[] a) {
            writeInt(a.length);
            for (int i = 0; i < a.length; i++) {
                writeString(a[i]);
            }
        }

        private void writeShortArray(short[] a) {
            writeInt(a.length);
            for (int i = 0; i < a.length; i++) {
                writeShort(a[i]);
            }
        }

        private void writeBooleanArray(boolean[] a) {
            writeInt(a.length);
            for (int i = 0; i < a.length; i++) {
                writeByte(a[i] ? 1 : 0);
            }
        }

        @FunctionalInterface
        static interface AddRefAndReturn {
            Object run(Object o);
        }

        private Object readObject() throws NumberFormatException {
            CompilerAsserts.neverPartOfCompilation();
            depth++;

            if (depth >= MAX_MARSHAL_STACK_DEPTH) {
                throw new MarshalError(ValueError, ErrorMessages.MAX_MARSHAL_STACK_DEPTH);
            }

            int code = readByte();
            int flag = code & FLAG_REF;
            int type = code & ~FLAG_REF;

            if (type == TYPE_REF) {
                depth--;
                return readReference();
            } else {
                int reference = refList.size();
                if (flag != 0) {
                    refList.add(null);
                }
                Object retval = readObject(type, (o) -> {
                    if (flag != 0) {
                        refList.set(reference, o);
                    }
                    return o;
                });
                depth--;
                return retval;
            }
        }

        private Object readObject(int type, AddRefAndReturn addRef) throws NumberFormatException {
            CompilerAsserts.neverPartOfCompilation();
            switch (type) {
                case TYPE_NULL:
                    return null;
                case TYPE_NONE:
                    return PNone.NONE;
                case TYPE_NOVALUE:
                    return PNone.NO_VALUE;
                case TYPE_STOPITER:
                    return PythonBuiltinClassType.StopIteration;
                case TYPE_ELLIPSIS:
                    return PEllipsis.INSTANCE;
                case TYPE_FALSE:
                    return false;
                case TYPE_TRUE:
                    return true;
                case TYPE_INT:
                    return addRef.run(readInt());
                case TYPE_INT64:
                    return addRef.run(readLong());
                case TYPE_BIG_INTEGER:
                    return readBigInteger();
                case TYPE_LONG:
                    return addRef.run(PFactory.createInt(language, readBigInteger()));
                case TYPE_FLOAT:
                    return addRef.run(readDoubleString());
                case TYPE_BINARY_FLOAT:
                    return addRef.run(readDouble());
                case TYPE_COMPLEX:
                    return addRef.run(PFactory.createComplex(language, readDoubleString(), readDoubleString()));
                case TYPE_BINARY_COMPLEX:
                    return addRef.run(PFactory.createComplex(language, readDouble(), readDouble()));
                case TYPE_STRING:
                    return addRef.run(PFactory.createBytes(language, readBytes()));
                case TYPE_ASCII_INTERNED:
                    return addRef.run(readAscii(readSize(), true));
                case TYPE_ASCII:
                    return addRef.run(readAscii(readSize(), false));
                case TYPE_SHORT_ASCII_INTERNED:
                    return addRef.run(readAscii(readByteSize(), true));
                case TYPE_SHORT_ASCII:
                    return addRef.run(readAscii(readByteSize(), false));
                case TYPE_INTERNED:
                    return addRef.run(readString(true));
                case TYPE_UNICODE:
                    return addRef.run(readString(false));
                case TYPE_SMALL_TUPLE:
                    int smallTupleSize = readByteSize();
                    Object[] smallTupleItems = new Object[smallTupleSize];
                    Object smallTuple = addRef.run(PFactory.createTuple(language, smallTupleItems));
                    readArray(smallTupleItems);
                    return smallTuple;
                case TYPE_TUPLE:
                    int tupleSize = readSize();
                    Object[] tupleItems = new Object[tupleSize];
                    Object tuple = addRef.run(PFactory.createTuple(language, tupleItems));
                    readArray(tupleItems);
                    return tuple;
                case TYPE_LIST:
                    int listSize = readSize();
                    Object[] listItems = new Object[listSize];
                    Object list = addRef.run(PFactory.createList(language, listItems));
                    readArray(listItems);
                    return list;
                case TYPE_DICT:
                    HashingStorage store = PDict.createNewStorage(0);
                    PDict dict = PFactory.createDict(language, store);
                    addRef.run(dict);
                    while (true) {
                        Object key = readObject();
                        if (key == null) {
                            break;
                        }
                        Object value = readObject();
                        if (value != null) {
                            store = HashingStorageSetItem.executeUncached(store, key, value);
                        }
                    }
                    dict.setDictStorage(store);
                    return dict;
                case TYPE_SET:
                case TYPE_FROZENSET:
                    int setSz = readSize();
                    HashingStorage setStore = EconomicMapStorage.create(setSz);
                    PBaseSet set;
                    if (type == TYPE_FROZENSET) {
                        set = PFactory.createFrozenSet(language, setStore);
                    } else {
                        set = PFactory.createSet(language, setStore);
                    }
                    addRef.run(set);
                    for (int i = 0; i < setSz; i++) {
                        Object key = readObject();
                        if (key == null) {
                            throw new MarshalError(PythonBuiltinClassType.TypeError, ErrorMessages.BAD_MARSHAL_DATA_NULL);
                        }
                        setStore = HashingStorageSetItem.executeUncached(setStore, key, PNone.NO_VALUE);
                    }
                    set.setDictStorage(setStore);
                    return set;
                case TYPE_GRAALPYTHON_CODE:
                    if (!allowCode) {
                        throw new MarshalError(ValueError, ErrorMessages.UNMARSHALLING_CODE_OBJECTS_DISALLOWED);
                    }
                    return addRef.run(readCode());
                case TYPE_GRAALPYTHON_CODE_UNIT:
                    if (!allowCode) {
                        throw new MarshalError(ValueError, ErrorMessages.UNMARSHALLING_CODE_OBJECTS_DISALLOWED);
                    }
                    return addRef.run(readRemovedCodeUnitPayload());
                case TYPE_GRAALPYTHON_DSL_CODE_UNIT:
                    if (!allowCode) {
                        throw new MarshalError(ValueError, ErrorMessages.UNMARSHALLING_CODE_OBJECTS_DISALLOWED);
                    }
                    return addRef.run(readBytecodeDSLCodeUnit());
                case TYPE_DSL_SOURCE:
                    return addRef.run(readSource());
                case TYPE_DSL_EMPTY_KEYWORDS:
                    return PKeyword.EMPTY_KEYWORDS;
                case TYPE_ARRAY:
                    return addRef.run(readJavaArray());
                default:
                    throw new MarshalError(ValueError, ErrorMessages.BAD_MARSHAL_DATA);
            }
        }

        private void writeString(TruffleString v) {
            InternalByteArray ba = v.switchEncodingUncached(Encoding.UTF_8, TranscodingErrorHandler.DEFAULT_KEEP_SURROGATES_IN_UTF8).getInternalByteArrayUncached(Encoding.UTF_8);
            writeSize(ba.getLength());
            writeBytes(ba.getArray(), ba.getOffset(), ba.getLength());
        }

        private void writeSource(Source source) {
            writeString(TruffleString.fromJavaStringUncached(source.getName(), TS_ENCODING));
        }

        private Source readSource() {
            String name = readString(false).toJavaStringUncached();
            if (sourceReference == null) {
                sourceReference = new SourceReference(name);
            }
            return sourceReference.getSource(language);
        }

        private TruffleString readString(boolean intern) {
            int sz = readInt();
            if (sz == 0) {
                return StringLiterals.T_EMPTY_STRING;
            }
            var utf8String = TruffleString.fromByteArrayUncached(readNBytes(sz), 0, sz, Encoding.UTF_8, false);
            var value = utf8String.switchEncodingUncached(TS_ENCODING, TranscodingErrorHandler.DEFAULT_KEEP_SURROGATES_IN_UTF8);
            if (intern) {
                return PythonUtils.internString(value);
            } else {
                return value;
            }
        }

        private void writeShortString(String v) throws IOException {
            byte[] bytes = v.getBytes(StandardCharsets.ISO_8859_1);
            assert bytes.length < 256;
            writeByte(bytes.length);
            out.write(bytes);
        }

        // Only used by readDoubleString() so no interning
        private TruffleString readShortString() {
            int sz = readByteSize();
            byte[] bytes = readNBytes(sz);
            return TruffleString.fromByteArrayWithCompactionUTF32Uncached(bytes, 0, sz, TruffleString.CompactionLevel.S1, false);
        }

        private Object readAscii(int sz, boolean intern) {
            byte[] bytes = readNBytes(sz);
            TruffleString value = TruffleString.fromByteArrayWithCompactionUTF32Uncached(bytes, 0, sz, TruffleString.CompactionLevel.S1, false);
            if (intern) {
                return PythonUtils.internString(value);
            } else {
                return value;
            }
        }

        private void readArray(Object[] items) throws NumberFormatException {
            for (int i = 0; i < items.length; i++) {
                Object item = readObject();
                if (item == null) {
                    throw new MarshalError(PythonBuiltinClassType.EOFError, ErrorMessages.BAD_MARSHAL_DATA);
                }
                items[i] = item;
            }
        }

        private Object readJavaArray() {
            int type = readByte();
            switch (type) {
                case ARRAY_TYPE_BYTE:
                    return readBytes();
                case ARRAY_TYPE_INT:
                    return readIntArray();
                case ARRAY_TYPE_LONG:
                    return readLongArray();
                case ARRAY_TYPE_DOUBLE:
                    return readDoubleArray();
                case ARRAY_TYPE_SHORT:
                    return readShortArray();
                case ARRAY_TYPE_BOOLEAN:
                    return readBooleanArray();
                case ARRAY_TYPE_STRING:
                    return readStringArray(false);
                case ARRAY_TYPE_OBJECT:
                    return readObjectArray();
                default:
                    throw CompilerDirectives.shouldNotReachHere("unknown array type");
            }
        }

        private int[] readIntArray() {
            int length = readInt();
            if (length == 0) {
                return EMPTY_INT_ARRAY;
            }
            int[] a = new int[length];
            for (int i = 0; i < length; i++) {
                a[i] = readInt();
            }
            return a;
        }

        private long[] readLongArray() {
            int length = readInt();
            if (length == 0) {
                return EMPTY_LONG_ARRAY;
            }
            long[] a = new long[length];
            for (int i = 0; i < length; i++) {
                a[i] = readLong();
            }
            return a;
        }

        private double[] readDoubleArray() {
            int length = readInt();
            if (length == 0) {
                return EMPTY_DOUBLE_ARRAY;
            }
            double[] a = new double[length];
            for (int i = 0; i < length; i++) {
                a[i] = readDouble();
            }
            return a;
        }

        private short[] readShortArray() {
            int length = readInt();
            if (length == 0) {
                return EMPTY_SHORT_ARRAY;
            }
            short[] a = new short[length];
            for (int i = 0; i < length; i++) {
                a[i] = readShort();
            }
            return a;
        }

        private boolean[] readBooleanArray() {
            int length = readInt();
            if (length == 0) {
                return EMPTY_BOOLEAN_ARRAY;
            }
            boolean[] a = new boolean[length];
            for (int i = 0; i < length; i++) {
                a[i] = readByte() != 0;
            }
            return a;
        }

        private TruffleString[] readStringArray(boolean intern) {
            int length = readInt();
            if (length == 0) {
                return EMPTY_TRUFFLESTRING_ARRAY;
            }
            TruffleString[] a = new TruffleString[length];
            for (int i = 0; i < length; i++) {
                a[i] = readString(intern);
            }
            return a;
        }

        private Object[] readObjectArray() {
            int length = readInt();
            if (length == 0) {
                return EMPTY_OBJECT_ARRAY;
            }
            Object[] a = new Object[length];
            for (int i = 0; i < length; i++) {
                a[i] = readObject();
            }
            return a;
        }

        private BytecodeDSLCodeUnit readCodeUnit() {
            int codeUnitType = readByte();
            return switch (codeUnitType) {
                case TYPE_GRAALPYTHON_CODE_UNIT -> readRemovedCodeUnitPayload();
                case TYPE_GRAALPYTHON_DSL_CODE_UNIT -> readBytecodeDSLCodeUnit();
                default -> throw CompilerDirectives.shouldNotReachHere();
            };
        }

        private BytecodeDSLCodeUnit readRemovedCodeUnitPayload() {
            throw new MarshalError(ValueError,
                            PythonUtils.tsLiteral(
                                            "Attempted to deserialize a code object from the removed legacy bytecode interpreter. Consider clearing or setting a different pycache folder."));
        }

        private BytecodeDSLCodeUnit readBytecodeDSLCodeUnit() {
            int executionBytecodeSize = readSize();
            int executionBytecodeOffset = -1;
            // If input is a ByteBufferDataInput, we can compute bytecode payload offsets, which
            // may allow us to release the buffer and re-load it from a file later.
            ByteBufferDataInput bufferIn = null;
            if (in instanceof ByteBufferDataInput asBufferIn) {
                bufferIn = asBufferIn;
                executionBytecodeOffset = bufferIn.position();
            }
            byte[] serializedExecution = readNBytes(executionBytecodeSize, new byte[executionBytecodeSize]);
            int bytecodeSize = readSize();
            int bytecodeOffset = -1;
            if (bufferIn != null) {
                bytecodeOffset = bufferIn.position();
            }
            byte[] serialized = readNBytes(bytecodeSize, new byte[bytecodeSize]);
            TruffleString name = readString(true);
            TruffleString qualname = readString(true);
            int argCount = readInt();
            int kwOnlyArgCount = readInt();
            int positionalOnlyArgCount = readInt();
            int flags = readInt();
            TruffleString[] names = readStringArray(true);
            TruffleString[] varnames = readStringArray(true);
            TruffleString[] cellvars = readStringArray(true);
            TruffleString[] freevars = readStringArray(true);
            Object[] constants = readObjectArray();
            int startLine = readInt();
            int startColumn = readInt();
            int endLine = readInt();
            int endColumn = readInt();
            int classcellIndex = readInt();
            int selfIndex = readInt();
            int yieldFromGeneratorIndex = readInt();
            int instrumentationDataIndex = readInt();
            int maxProfileCEventStackSize = readInt();

            BytecodeSupplier provider = new BytecodeSupplier(serializedExecution, serialized, bytecodeFile, sourceReference,
                            executionBytecodeOffset, executionBytecodeSize, bytecodeOffset, bytecodeSize, cacheKey);
            return new BytecodeDSLCodeUnit(name, qualname, argCount, kwOnlyArgCount, positionalOnlyArgCount, flags, names, varnames, cellvars, freevars, constants,
                            startLine, startColumn, endLine, endColumn, classcellIndex, selfIndex, yieldFromGeneratorIndex, instrumentationDataIndex, maxProfileCEventStackSize, provider);
        }

        private void writeCodeUnit(BytecodeDSLCodeUnit code) throws IOException {
            writeByte(TYPE_GRAALPYTHON_DSL_CODE_UNIT);
            writeBytecodeDSLCodeUnit(code);
        }

        private void writeBytecodeDSLCodeUnit(BytecodeDSLCodeUnit code) throws IOException {
            /*
             * Each code unit stores length-prefixed execution and builder payloads, followed by
             * its Python metadata.
             *
             * Nested code units referenced by MakeFunction are stored in co_consts; the
             * MakeFunction instruction itself carries only the integer index into this constants
             * array.
             */
            SerializedBytecode serialized = code.getSerialized(language);
            writeBytes(serialized.executionBytecode());
            writeBytes(serialized.builderBytecode());
            writeString(code.name);
            writeString(code.qualname);
            writeInt(code.argCount);
            writeInt(code.kwOnlyArgCount);
            writeInt(code.positionalOnlyArgCount);
            writeInt(code.flags);
            writeStringArray(code.names);
            writeStringArray(code.varnames);
            writeStringArray(code.cellvars);
            writeStringArray(code.freevars);
            writeObjectArray(code.constants);
            writeInt(code.startLine);
            writeInt(code.startColumn);
            writeInt(code.endLine);
            writeInt(code.endColumn);
            writeInt(code.classcellIndex);
            writeInt(code.selfIndex);
            writeInt(code.yieldFromGeneratorIndex);
            writeInt(code.instrumentationDataIndex);
            writeInt(code.maxProfileCEventStackSize);
        }

        private PCode readCode() {
            TruffleString fileName = readString(true);
            int flags = readInt();
            BytecodeDSLCodeUnit code = readCodeUnit();
            int firstLineNo = readInt();
            byte[] lnoTab = readBytes();
            com.oracle.graal.python.util.Supplier<CallTarget> supplier = () -> {
                String jName = code.qualname.toJavaStringUncached();
                Source source = Source.newBuilder(PythonLanguage.ID, "", jName).content(Source.CONTENT_NONE).build();
                PythonLanguage language = this.language;
                if (sourceReference != null && sourceReference.sourceFile != null) {
                    language.registerOriginalFile(source, sourceReference.sourceFile);
                }
                return language.callTargetFromBytecode(source, code);
            };
            CallTarget callTarget;
            if (language.isSingleContext() || cacheKey == 0) {
                callTarget = supplier.get();
            } else {
                callTarget = language.cacheBytecodeTarget(fileName, cacheKey, supplier);
            }
            return PFactory.createCode(language, (RootCallTarget) callTarget, flags, firstLineNo, lnoTab, fileName);
        }
    }

    @TruffleBoundary
    public static byte[] serializeCodeUnit(Node locationForRaise, PythonLanguage language, BytecodeDSLCodeUnit code) {
        try {
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            Marshal marshal = new Marshal(language, CURRENT_VERSION, new DataOutputStream(bytes), true);
            marshal.writeCodeUnit(code);
            return bytes.toByteArray();
        } catch (IOException e) {
            throw CompilerDirectives.shouldNotReachHere(e);
        } catch (Marshal.MarshalError me) {
            throw PRaiseNode.raiseStatic(locationForRaise, me.type, me.message, me.arguments);
        } catch (ReparseError e) {
            throw PRaiseNode.raiseStatic(locationForRaise, SystemError, ErrorMessages.FAILED_TO_REPARSE_BYTECODE_FILE);
        }
    }

    @TruffleBoundary
    public static BytecodeDSLCodeUnit deserializeCodeUnit(Node node, PythonLanguage language, byte[] bytes) {
        try {
            Marshal marshal = new Marshal(language, bytes, bytes.length, 0, true);
            return marshal.readCodeUnit();
        } catch (Marshal.MarshalError me) {
            throw PRaiseNode.raiseStatic(node, me.type, me.message, me.arguments);
        } catch (NumberFormatException e) {
            throw PRaiseNode.raiseStatic(node, ValueError, ErrorMessages.BAD_MARSHAL_DATA_S, e.getMessage());
        }
    }

    private static final class SourceReference {
        private String name;
        private final TruffleFile sourceFile;
        private Source source;

        SourceReference(String name) {
            this.name = name;
            this.sourceFile = null;
        }

        SourceReference(TruffleFile sourceFile) {
            this.sourceFile = sourceFile;
        }

        synchronized Source getSource(PythonLanguage language) {
            if (source == null) {
                String sourceName = sourceFile != null ? sourceFile.getPath() : name;
                source = Source.newBuilder(PythonLanguage.ID, "", sourceName).content(Source.CONTENT_NONE).build();
                if (sourceFile != null) {
                    language.registerOriginalFile(source, sourceFile);
                }
            }
            return source;
        }
    }

    public static class BytecodeSupplier extends BytecodeDSLCodeUnit.BytecodeSupplier {
        private byte[] serializedExecution;
        private byte[] serialized;
        // Original file for reparsing
        private final TruffleFile bytecodeFile;
        private final SourceReference sourceReference;
        // Offsets within the bytecode file, pointing directly at the corresponding DSL payload.
        private final int executionBytecodeOffset;
        private final int executionBytecodeSize;
        private final int bytecodeOffset;
        private final int bytecodeSize;
        private final long cacheKey;

        public BytecodeSupplier(byte[] serializedExecution, byte[] serialized, TruffleFile bytecodeFile, SourceReference sourceReference,
                        int executionBytecodeOffset, int executionBytecodeSize, int bytecodeOffset, int bytecodeSize, long cacheKey) {
            this.serializedExecution = serializedExecution;
            this.serialized = serialized;
            this.bytecodeFile = bytecodeFile;
            this.sourceReference = sourceReference;
            this.executionBytecodeOffset = executionBytecodeOffset;
            this.executionBytecodeSize = executionBytecodeSize;
            this.bytecodeOffset = bytecodeOffset;
            this.bytecodeSize = bytecodeSize;
            this.cacheKey = cacheKey;
        }

        @Override
        public PBytecodeDSLRootNode createRootNode(PythonLanguage language) {
            BytecodeRootNodes<PBytecodeDSLRootNode> deserialized;
            try {
                PBytecodeDSLDeserializer deserializer = new PBytecodeDSLDeserializer(language, sourceReference);
                Function<BytecodeConfig, DataInput> executionBytecodeInput = (config) -> {
                    // Execution bytecodes bypass builder validation and must not be used for untrusted code.
                    if (!language.getSandboxPolicy().isStricterThan(SandboxPolicy.ISOLATED) && config.matches(INITIAL_BYTECODE_CONFIG)) {
                        return SerializationUtils.createByteBufferDataInput(ByteBuffer.wrap(getExecutionBytecode()));
                    }
                    return null;
                };

                deserialized = PBytecodeDSLRootNodeGen.BYTECODE.deserializeExecutionBytecode(language, INITIAL_BYTECODE_CONFIG,
                                () -> SerializationUtils.createByteBufferDataInput(ByteBuffer.wrap(getBytecode())), executionBytecodeInput, deserializer);
            } catch (IOException e) {
                throw CompilerDirectives.shouldNotReachHere("Deserialization error.");
            }
            if (bytecodeFile != null && bytecodeOffset >= 0 && cacheKey != 0 && !language.getEngineOption(PythonOptions.KeepBytecodeInMemory)) {
                // Free the serialized payloads; we will fetch them from the file if needed again.
                serializedExecution = null;
                serialized = null;
            }
            assert deserialized.count() == 1;
            return deserialized.getNode(0);
        }

        byte[] getBytecodeFromFile(int offset, int size) {
            try (SeekableByteChannel channel = bytecodeFile.newByteChannel(Set.of(StandardOpenOption.READ))) {
                ByteBuffer buffer = ByteBuffer.allocate(16);
                boolean headerRead = readFully(channel, buffer);
                byte[] header = buffer.array();
                if (!headerRead) {
                    throw new ReparseError("EOF when reparsing: " + bytecodeFile);
                }
                if (!Arrays.equals(header, 0, 4, MAGIC_NUMBER_BYTES, 0, 4)) {
                    throw new ReparseError("Invalid bytecode file: " + bytecodeFile);
                }
                if (ARRAY_ACCESSOR_LE.getLong(header, 8) != cacheKey) {
                    throw new ReparseError("Bytecode file was modified (header mismatch): " + bytecodeFile);
                }
                buffer = ByteBuffer.allocate(size);
                channel.position(offset);
                if (!readFully(channel, buffer)) {
                    throw new ReparseError("EOF when reparsing: " + bytecodeFile);
                }
                return buffer.array();
            } catch (IOException e) {
                throw new ReparseError("IOError when reparsing: " + bytecodeFile);
            }
        }

        private static boolean readFully(SeekableByteChannel channel, ByteBuffer buffer) throws IOException {
            while (buffer.hasRemaining()) {
                if (channel.read(buffer) < 0) {
                    return false;
                }
            }
            return true;
        }

        private byte[] getBytecode() {
            byte[] bytes = serialized;
            if (bytes != null) {
                return bytes;
            }
            return getBytecodeFromFile(bytecodeOffset, bytecodeSize);
        }

        private byte[] getExecutionBytecode() {
            byte[] bytes = serializedExecution;
            if (bytes != null) {
                return bytes;
            }
            return getBytecodeFromFile(executionBytecodeOffset, executionBytecodeSize);
        }

        @Override
        public SerializedBytecode createSerializedBytecode(PythonLanguage language) {
            return new SerializedBytecode(getBytecode(), getExecutionBytecode());
        }
    }

    public static class PBytecodeDSLSerializer implements BytecodeSerializer {
        private final PythonLanguage language;

        public PBytecodeDSLSerializer(PythonLanguage language) {
            this.language = language;
        }

        @TruffleBoundary
        public void serialize(SerializerContext context, DataOutput buffer, Object object) throws IOException {
            /*
             * Each serialized encoding must be independently deserializable because the DSL may
             * deserialize objects in a different order than they are serialized. To prevent
             * Marshal from emitting references to already-emitted objects, use a fresh instance.
             * References within this object graph are still possible; those are OK.
             */
            // Child code units belong to co_consts, outside the DSL payload.
            new Marshal(language, CURRENT_VERSION, buffer, false).writeObject(object);
        }
    }

    private static final class PBytecodeDSLDeserializer implements BytecodeDeserializer {
        private final PythonLanguage language;
        private final SourceReference sourceReference;

        PBytecodeDSLDeserializer(PythonLanguage language, SourceReference sourceReference) {
            this.language = language;
            this.sourceReference = sourceReference;
        }

        /**
         * @see PBytecodeDSLSerializer#serialize
         */
        @Override
        public Object deserialize(DeserializerContext context, DataInput buffer) {
            /*
             * The serializer uses a fresh Marshal instance for each object. Mirror that here so
             * that the encodings agree.
             */
            Marshal marshal = new Marshal(language, buffer, null, false);
            marshal.sourceReference = sourceReference;
            return marshal.readObject();
        }
    }

    public static final class ReparseError extends RuntimeException {
        static final long serialVersionUID = 5323687983726237119L;

        public ReparseError(String message) {
            super(message);
        }
    }

    @TruffleBoundary
    public static Object fromBytecodeFile(PythonLanguage language, TruffleFile bytecodeFile, TruffleFile sourceFile, byte[] bytes, int offset, int length, long cacheKey) throws IOException {
        MarshalModuleBuiltins.Marshal marshal = new MarshalModuleBuiltins.Marshal(language, bytes, length + offset, cacheKey, true, bytecodeFile);
        marshal.sourceReference = sourceFile == null ? null : new SourceReference(sourceFile);
        marshal.in.skipBytes(offset);
        return marshal.readObject();
    }
}
