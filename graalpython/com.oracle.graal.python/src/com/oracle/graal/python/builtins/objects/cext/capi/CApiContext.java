/*
 * Copyright (c) 2019, 2026, Oracle and/or its affiliates. All rights reserved.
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
package com.oracle.graal.python.builtins.objects.cext.capi;

import static com.oracle.graal.python.PythonLanguage.CONTEXT_INSENSITIVE_SINGLETONS;
import static com.oracle.graal.python.builtins.PythonBuiltinClassType.SystemError;
import static com.oracle.graal.python.builtins.objects.PythonAbstractObject.UNINITIALIZED;
import static com.oracle.graal.python.builtins.objects.cext.capi.transitions.CApiTransitions.drainReferenceQueueNow;
import static com.oracle.graal.python.builtins.objects.cext.structs.CStructAccess.readLongField;
import static com.oracle.graal.python.builtins.objects.cext.structs.CStructAccess.writePtrField;
import static com.oracle.graal.python.builtins.objects.object.PythonObject.IMMORTAL_REFCNT;
import static com.oracle.graal.python.nodes.BuiltinNames.T___GRAALPYTHON__;
import static com.oracle.graal.python.nodes.SpecialAttributeNames.T___FILE__;
import static com.oracle.graal.python.nodes.StringLiterals.T_DASH;
import static com.oracle.graal.python.nodes.StringLiterals.T_DOT;
import static com.oracle.graal.python.nodes.StringLiterals.T_EMPTY_STRING;
import static com.oracle.graal.python.nodes.StringLiterals.T_UNDERSCORE;
import static com.oracle.graal.python.runtime.nativeaccess.NativeMemory.NULLPTR;
import static com.oracle.graal.python.runtime.nativeaccess.NativeMemory.free;
import static com.oracle.graal.python.util.PythonUtils.TS_ENCODING;
import static com.oracle.graal.python.util.PythonUtils.toTruffleStringUncached;
import static com.oracle.graal.python.util.PythonUtils.tsLiteral;

import java.io.IOException;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.ref.Reference;
import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.locks.ReentrantLock;
import java.util.logging.Level;

import org.graalvm.collections.Pair;
import org.graalvm.shadowed.com.ibm.icu.impl.Punycode;
import org.graalvm.shadowed.com.ibm.icu.text.StringPrepParseException;

import com.oracle.graal.python.PythonLanguage;
import com.oracle.graal.python.annotations.CApiConstant;
import com.oracle.graal.python.annotations.CApiUpcallTarget;
import com.oracle.graal.python.annotations.NativeSimpleType;
import com.oracle.graal.python.builtins.PythonBuiltinClassType;
import com.oracle.graal.python.builtins.modules.cext.PythonCApiAssertions;
import com.oracle.graal.python.builtins.modules.cext.PythonCextBuiltinRegistry;
import com.oracle.graal.python.builtins.modules.cext.PythonCextBuiltins.CApiBuiltinExecutable;
import com.oracle.graal.python.builtins.objects.PNone;
import com.oracle.graal.python.builtins.objects.PythonAbstractObject;
import com.oracle.graal.python.builtins.objects.bytes.PBytes;
import com.oracle.graal.python.builtins.objects.capsule.PyCapsule;
import com.oracle.graal.python.builtins.objects.cext.capi.ExternalFunctionNodesFactory.PyObjectCheckFunctionResultNodeGen;
import com.oracle.graal.python.builtins.objects.cext.capi.transitions.CApiTiming;
import com.oracle.graal.python.builtins.objects.cext.capi.transitions.CApiTransitions;
import com.oracle.graal.python.builtins.objects.cext.capi.transitions.NativeImagePinningSupport;
import com.oracle.graal.python.builtins.objects.cext.capi.transitions.PinnedGraalPyObject;
import com.oracle.graal.python.builtins.objects.cext.capi.transitions.NativeCompanions;
import com.oracle.graal.python.builtins.objects.cext.capi.transitions.CApiTransitions.FirstToNativeNode;
import com.oracle.graal.python.builtins.objects.cext.capi.transitions.CApiTransitions.HandleContext;
import com.oracle.graal.python.builtins.objects.cext.capi.transitions.CApiTransitions.HandlePointerConverter;
import com.oracle.graal.python.builtins.objects.cext.capi.transitions.CApiTransitions.NativeToPythonInternalNode;
import com.oracle.graal.python.builtins.objects.cext.capi.transitions.CApiTransitions.PythonToNativeInternalNode;
import com.oracle.graal.python.builtins.objects.cext.capi.transitions.GraalPyUnicodeObjectUtil;
import com.oracle.graal.python.builtins.objects.cext.capi.transitions.ReferenceQueueCoordinator;
import com.oracle.graal.python.builtins.objects.cext.common.CExtCommonNodes.TransformExceptionFromNativeNode;
import com.oracle.graal.python.builtins.objects.cext.common.LoadCExtException.ApiInitException;
import com.oracle.graal.python.builtins.objects.cext.common.LoadCExtException.ImportException;
import com.oracle.graal.python.builtins.objects.cext.copying.NativeLibraryLocator;
import com.oracle.graal.python.builtins.objects.cext.structs.CFields;
import com.oracle.graal.python.builtins.objects.cext.structs.CStructAccess;
import com.oracle.graal.python.builtins.objects.cext.structs.CStructAccessFactory.WriteObjectNewRefNodeGen;
import com.oracle.graal.python.builtins.objects.cext.structs.CStructs;
import com.oracle.graal.python.builtins.objects.dict.PDict;
import com.oracle.graal.python.builtins.objects.exception.PBaseException;
import com.oracle.graal.python.builtins.objects.frame.PFrame;
import com.oracle.graal.python.builtins.objects.ints.PInt;
import com.oracle.graal.python.builtins.objects.module.PythonModule;
import com.oracle.graal.python.builtins.objects.object.PythonObject;
import com.oracle.graal.python.builtins.objects.str.PString;
import com.oracle.graal.python.builtins.objects.str.StringNodes;
import com.oracle.graal.python.builtins.objects.str.StringUtils;
import com.oracle.graal.python.builtins.objects.type.PythonManagedClass;
import com.oracle.graal.python.builtins.objects.type.TypeFlags;
import com.oracle.graal.python.builtins.objects.type.TypeNodes.GetTypeFlagsNode;
import com.oracle.graal.python.lib.PyObjectHashNode;
import com.oracle.graal.python.nodes.ErrorMessages;
import com.oracle.graal.python.nodes.PRaiseNode;
import com.oracle.graal.python.nodes.function.BuiltinFunctionRootNode;
import com.oracle.graal.python.nodes.object.GetClassNode;
import com.oracle.graal.python.nodes.statement.AbstractImportNode;
import com.oracle.graal.python.runtime.GilNode;
import com.oracle.graal.python.runtime.IndirectCallData.BoundaryCallData;
import com.oracle.graal.python.runtime.PosixConstants;
import com.oracle.graal.python.runtime.PythonContext;
import com.oracle.graal.python.runtime.PythonContext.CApiState;
import com.oracle.graal.python.runtime.PythonContext.PythonThreadState;
import com.oracle.graal.python.runtime.PythonOptions;
import com.oracle.graal.python.runtime.exception.ExceptionUtils;
import com.oracle.graal.python.runtime.exception.PException;
import com.oracle.graal.python.runtime.nativeaccess.NativeAccessSupport;
import com.oracle.graal.python.runtime.nativeaccess.NativeContext;
import com.oracle.graal.python.runtime.nativeaccess.NativeFunctionPointer;
import com.oracle.graal.python.runtime.nativeaccess.NativeLibrary;
import com.oracle.graal.python.runtime.nativeaccess.NativeLibraryLoadException;
import com.oracle.graal.python.runtime.nativeaccess.NativeMemory;
import com.oracle.graal.python.runtime.nativeaccess.NativeSignature;
import com.oracle.graal.python.runtime.object.PFactory;
import com.oracle.graal.python.util.ConcurrentWeakSet;
import com.oracle.graal.python.util.Function;
import com.oracle.graal.python.util.PythonSystemThreadTask;
import com.oracle.graal.python.util.PythonUtils;
import com.oracle.graal.python.util.SuppressFBWarnings;
import com.oracle.graal.python.util.WeakIdentityHashMap;
import com.oracle.truffle.api.CompilerAsserts;
import com.oracle.truffle.api.CompilerDirectives;
import com.oracle.truffle.api.CompilerDirectives.CompilationFinal;
import com.oracle.truffle.api.CompilerDirectives.TruffleBoundary;
import com.oracle.truffle.api.CompilerDirectives.ValueType;
import com.oracle.truffle.api.RootCallTarget;
import com.oracle.truffle.api.ThreadLocalAction;
import com.oracle.truffle.api.TruffleContext;
import com.oracle.truffle.api.TruffleFile;
import com.oracle.truffle.api.TruffleLanguage.Env;
import com.oracle.truffle.api.TruffleLogger;
import com.oracle.truffle.api.TruffleSafepoint;
import com.oracle.truffle.api.exception.AbstractTruffleException;
import com.oracle.truffle.api.interop.TruffleObject;
import com.oracle.truffle.api.nodes.ExplodeLoop;
import com.oracle.truffle.api.nodes.ExplodeLoop.LoopExplosionKind;
import com.oracle.truffle.api.nodes.Node;
import com.oracle.truffle.api.strings.TruffleString;
import com.oracle.truffle.api.strings.TruffleString.CodeRange;

import sun.misc.Unsafe;

public final class CApiContext {

    /**
     * CApiContext is initialized at image build time. Freeze the selected GC's capability in the
     * image; on the JVM and with unsupported image GCs, retain the handle-table implementation.
     */
    public static final boolean USE_PINNED_NATIVE_COMPANIONS = NativeImagePinningSupport.USE_PINNED_NATIVE_COMPANIONS;
    private static final TruffleString T_PY_INIT = tsLiteral("PyInit_");
    private static final TruffleString T_PY_INIT_U = tsLiteral("PyInitU_");
    private static final TruffleString T_PY_MOD_EXPORT = tsLiteral("PyModExport_");
    private static final TruffleString T_PY_MOD_EXPORT_U = tsLiteral("PyModExportU_");
    private static final TruffleString T_GRAALPY_TEST_CAPI = tsLiteral("_testcapi");
    private static final TruffleString T_GRAALPY_TEST_CAPI_NAME = tsLiteral("__graalpython__._testcapi");

    public static final String LOGGER_CAPI_NAME = CApiLoggers.LOGGER_NAME;

    private static final CApiTiming TIMING_INVOKE_MODULE_INIT = CApiTiming.create(true, "invokeModuleInit");
    private static final CApiTiming TIMING_INVOKE_CAPI_INIT = CApiTiming.create(true, "invokeCApiInit");
    private static final CApiTiming TIMING_INVOKE_GET_FINALIZE_CAPI_POINTER = CApiTiming.create(true, "invokeGetFinalizeCApiPointer");
    private static final TruffleString C_API_UNSUPPORTED = tsLiteral(
                    "The C API is unsupported on this JDK and/or platform, either because JEP 454 is not supported here or native access was expressly forbidden.");

    private static final TruffleLogger LOGGER = PythonLanguage.getLogger(LOGGER_CAPI_NAME);
    public static final TruffleLogger GC_LOGGER = PythonLanguage.getLogger(CApiContext.LOGGER_CAPI_NAME + ".gc");
    private static final String COULD_NOT_LOAD_MODULE_FORMAT = """
                    could not load module %s (real path: %s) from virtual file system.

                    !!! Please try to run with java system property org.graalvm.python.vfs.extractOnStartup=true !!!
                    See also: https://www.graalvm.org/python/docs/#graalpy-troubleshooting""";

    /** Native pointers for context-insensitive singletons like {@link PNone#NONE}. */
    @CompilationFinal(dimensions = 1) private final long[] singletonNativePtrs;
    private final PythonContext context;
    private final byte[] hashSecret;
    /** The library object representing 'libpython.*.so' or similar. */
    private final NativeLibrary library;
    private final String libraryName;

    /**
     * Pointer to the native {@code GCState GC state}. This corresponds to CPython's
     * {@code PyInterpreterState.gc}.
     */
    private long gcState;

    /** Same as {@code import.c: extensions} but we don't keep a PDict; just a bare Java HashMap. */
    private final HashMap<Pair<TruffleString, TruffleString>, PythonModule> extensions = new HashMap<>(4);

    /** corresponds to {@code unicodeobject.c: interned} */
    private final ConcurrentWeakSet<PString> pstringInterningCache = new ConcurrentWeakSet<>();
    private final WeakIdentityHashMap<PythonManagedClass, ManagedTypeNativeMetadata> nativeTypeMetadata = new WeakIdentityHashMap<>();

    private static final int CHARACTER_SINGLETON_LENGTH = 256;
    /** Context-local equivalents of CPython's immortal one-byte bytes singletons. */
    private long bytesCharacters = NULLPTR;
    /** Context-local equivalents of CPython's immortal Latin-1 Unicode singletons. */
    private long unicodeCharacters = NULLPTR;
    private final ArrayList<Object> modulesByIndex = new ArrayList<>(0);

    public Object timezoneType;
    private PyCapsule pyDateTimeCAPICapsule;

    /**
     * Same as {@link #nativeCAPISymbols} if there is only one context per JVM (i.e. just one engine
     * in single-context mode). Will be {@code null} in case of multiple contexts.
     */
    @CompilationFinal(dimensions = 1) private static NativeFunctionPointer[] nativeCAPISymbolsSingleContext;
    private static boolean nativeCAPISymbolsSingleContextUsed;

    /**
     * A private (i.e. per-context) table of native C API symbols.
     */
    @CompilationFinal(dimensions = 1) private final NativeFunctionPointer[] nativeCAPISymbols;
    private long nativeCAPIMetadataPtr = NULLPTR;

    public static boolean isSpecialSingleton(Object delegate) {
        return getSingletonNativeWrapperIdx(delegate) != -1;
    }

    @TruffleBoundary
    public static TruffleString getBaseName(TruffleString name) {
        int len = TruffleString.CodePointLengthNode.getUncached().execute(name, TS_ENCODING);
        if (len == 1) {
            return name.equalsUncached(T_DOT, TS_ENCODING) ? T_EMPTY_STRING : name;
        }
        int idx = name.lastIndexOfStringUncached(T_DOT, len, 0, TS_ENCODING);
        if (idx < 0) {
            return name;
        }
        if (idx == len - 1) {
            return T_EMPTY_STRING;
        }
        return name.substringUncached(idx + 1, len - idx - 1, TS_ENCODING, true);
    }

    @TruffleBoundary
    public static PException wrapJavaException(Throwable e, Node raisingNode) {
        TruffleString message = toTruffleStringUncached(e.getMessage());
        PBaseException excObject = PFactory.createBaseException(PythonLanguage.get(null), SystemError, message != null ? message : toTruffleStringUncached(e.toString()),
                        PythonUtils.EMPTY_OBJECT_ARRAY);
        return ExceptionUtils.wrapJavaException(e, raisingNode, excObject);
    }

    public PythonContext getContext() {
        return context;
    }

    public NativeLibrary getLibrary() {
        return library;
    }

    public String getLibraryName() {
        return libraryName;
    }

    private record ClosureInfo(Object delegate, Object executable, long pointer) {
    }

    /**
     * A simple helper object that just remembers the name and the path of the original module spec
     * object and also keeps a reference to it. This should avoid redundant attribute reads.
     */
    @ValueType
    public static final class ModuleSpec {
        public final TruffleString name;
        public final TruffleString path;
        public final Object originalModuleSpec;
        private TruffleString encodedName;
        private boolean ascii;

        public ModuleSpec(TruffleString name, TruffleString path, Object originalModuleSpec) {
            this.name = name;
            this.path = path;
            this.originalModuleSpec = originalModuleSpec;
        }

        /**
         * Get the variable part of a module's export symbol name. For non-ASCII-named modules, the
         * name is encoded as per PEP 489. The hook_prefix pointer is set to either
         * ascii_only_prefix or nonascii_prefix, as appropriate.
         */
        @TruffleBoundary
        TruffleString getEncodedName() {
            if (encodedName != null) {
                return encodedName;
            }

            // Get the short name (substring after last dot)
            TruffleString basename = getBaseName(name);

            boolean canEncode = canEncode(basename);

            if (canEncode) {
                ascii = true;
            } else {
                ascii = false;
                try {
                    basename = TruffleString.fromJavaStringUncached(Punycode.encode(basename.toJavaStringUncached(), null).toString(), PythonUtils.TS_ENCODING);
                } catch (StringPrepParseException e) {
                    throw CompilerDirectives.shouldNotReachHere();
                }
            }

            // replace '-' by '_'; note: this is fast and does not use regex
            return (encodedName = StringNodes.StringReplaceNode.getUncached().execute(basename, T_DASH, T_UNDERSCORE, -1));
        }

        @TruffleBoundary
        private static boolean canEncode(TruffleString basename) {
            return TruffleString.GetCodeRangeNode.getUncached().execute(basename, PythonUtils.TS_ENCODING) == CodeRange.ASCII;
        }

        @TruffleBoundary
        public TruffleString getInitFunctionName() {
            // 'getEncodedName' also sets 'ascii' and must therefore be called before 'ascii' is queried
            TruffleString s = getEncodedName();
            return StringUtils.cat((ascii ? T_PY_INIT : T_PY_INIT_U), s);
        }

        public TruffleString getModExecFunctionName() {
            CompilerAsserts.neverPartOfCompilation();
            assert PythonContext.get(null).getOption(PythonOptions.EnableAbi3t);
            // 'getEncodedName' also sets 'ascii' and must therefore be called before 'ascii' is queried
            TruffleString s = getEncodedName();
            return StringUtils.cat((ascii ? T_PY_MOD_EXPORT : T_PY_MOD_EXPORT_U), s);
        }
    }

    /*
     * The key is the executable instance, i.e., an instance of a class that exports the
     * InteropLibrary.
     */
    private final HashMap<Object, ClosureInfo> callableClosureByExecutable = new HashMap<>();
    private final HashMap<Long, ClosureInfo> callableClosures = new HashMap<>();

    /**
     * Table of all requested {@code PyMethodDef} structures. We keep them in this table because in
     * CPython, those are usually statically allocated (or at least immortal) and once hand out a
     * pointer for a {@code PyMethodDef}, we need to ensure that it stays valid until the end.
     */
    private final HashMap<PyMethodDefHelper, Long> methodDefinitions = new HashMap<>(4);

    private final NativeLibraryLocator nativeLibraryLocator;

    private final BackgroundGCTask gcTask;
    private Thread backgroundGCTaskThread;
    private final ReferenceQueueWatcherTask referenceQueueWatcherTask;

    public final int obRefcntOffset;

    public static TruffleLogger getLogger(Class<?> clazz) {
        return CApiLoggers.getLogger(clazz);
    }

    public static String getNativeCompanionBackend() {
        return USE_PINNED_NATIVE_COMPANIONS ? "pinned" : "handle-table";
    }

    public CApiContext(PythonContext context, NativeLibrary library, NativeLibraryLocator locator) {
        CompilerAsserts.neverPartOfCompilation();
        LOGGER.config("Native companion backend: " + getNativeCompanionBackend());
        this.context = context;
        this.hashSecret = context.createHashSecret();
        this.library = library;
        this.libraryName = locator.getCapiLibrary();

        this.nativeCAPISymbols = new NativeFunctionPointer[NativeCAPISymbol.values().length];
        this.nativeLibraryLocator = locator;
        this.obRefcntOffset = PinnedGraalPyObject.init(context);

        // initialize singleton native pointers array
        singletonNativePtrs = new long[CONTEXT_INSENSITIVE_SINGLETONS.length];
        Arrays.fill(singletonNativePtrs, UNINITIALIZED);

        this.gcTask = new BackgroundGCTask(context);
        this.referenceQueueWatcherTask = new ReferenceQueueWatcherTask(context);
    }

    @TruffleBoundary
    public static String asHex(Object ptr) {
        if (ptr instanceof Number) {
            return "0x" + Long.toHexString(((Number) ptr).longValue());
        }
        return Objects.toString(ptr);
    }

    public byte[] getHashSecret() {
        return hashSecret;
    }

    public ConcurrentWeakSet<PString> getPstringInterningCache() {
        return pstringInterningCache;
    }

    @TruffleBoundary
    public ManagedTypeNativeMetadata getNativeTypeMetadata(PythonManagedClass type) {
        assert context.ownsGil();
        ManagedTypeNativeMetadata metadata = nativeTypeMetadata.get(type);
        if (metadata == null) {
            metadata = new ManagedTypeNativeMetadata();
            nativeTypeMetadata.put(type, metadata);
        }
        return metadata;
    }

    @TruffleBoundary
    public void updateNativeTypeName(PythonManagedClass type, boolean qualified) {
        assert context.ownsGil();
        long pointer = type.getNativePointer();
        if ((GetTypeFlagsNode.executeUncached(type) & TypeFlags.HEAPTYPE) != 0) {
            PString value = getNativeTypeMetadata(type).getName(type, qualified);
            WriteObjectNewRefNodeGen.getUncached().write(pointer,
                            qualified ? CFields.PyHeapTypeObject__ht_qualname : CFields.PyHeapTypeObject__ht_name, value);
            if (!qualified) {
                writePtrField(pointer, CFields.PyTypeObject__tp_name, context.stringToNativeUtf8Bytes(type.getName(), true));
            }
        }
    }

    public long getOrCreateBytesCharacters() {
        CompilerAsserts.neverPartOfCompilation();
        if (bytesCharacters != NULLPTR) {
            return bytesCharacters;
        }

        assert context.getCApiState() == CApiState.INITIALIZING;
        assert context.getcApiInitializationLock().isHeldByCurrentThread();

        long ptrArray = NativeMemory.callocPtrArray(CHARACTER_SINGLETON_LENGTH);
        for (int i = 0; i < CHARACTER_SINGLETON_LENGTH; i++) {
            PBytes bytes = PFactory.createBytes(getContext().getLanguage(), new byte[]{(byte) i});
            long pointer = FirstToNativeNode.executeUncached(bytes, IMMORTAL_REFCNT);
            bytes.setNativePointer(pointer);
            NativeMemory.writePtrArrayElement(ptrArray, i, pointer);
        }
        bytesCharacters = ptrArray;
        return ptrArray;
    }

    public long getOrCreateUnicodeCharacters() {
        CompilerAsserts.neverPartOfCompilation();
        if (unicodeCharacters != NULLPTR) {
            return unicodeCharacters;
        }

        assert context.getCApiState() == CApiState.INITIALIZING;
        assert context.getcApiInitializationLock().isHeldByCurrentThread();

        long ptrArray = NativeMemory.callocPtrArray(CHARACTER_SINGLETON_LENGTH);
        for (int i = 0; i < CHARACTER_SINGLETON_LENGTH; i++) {
            TruffleString value = PythonUtils.internString(TruffleString.fromCodePointUncached(i, PythonUtils.TS_ENCODING));
            PString string = PFactory.createString(getContext().getLanguage(), value);
            PString interned = pstringInterningCache.intern(string, s -> s);
            assert interned == string;
            long pointer = FirstToNativeNode.executeUncached(string, IMMORTAL_REFCNT);
            string.setNativePointer(pointer);
            long rawPointer = HandlePointerConverter.pointerToStub(pointer);
            CStructAccess.writeLongField(rawPointer, CFields.GraalPyUnicodeObject__hash, PyObjectHashNode.executeUncached(string));
            // Keep kind == 0 and data == NULL so Unicode data is materialized only on demand.
            GraalPyUnicodeObjectUtil.setInterned(rawPointer, GraalPyUnicodeObjectUtil.GRAALPY_UNICODE_INTERN_STATE_INTERNED);
            NativeMemory.writePtrArrayElement(ptrArray, i, pointer);
        }
        unicodeCharacters = ptrArray;
        return ptrArray;
    }

    @ExplodeLoop(kind = LoopExplosionKind.FULL_UNROLL_UNTIL_RETURN)
    static int getSingletonNativeWrapperIdx(Object obj) {
        for (int i = 0; i < CONTEXT_INSENSITIVE_SINGLETONS.length; i++) {
            if (CONTEXT_INSENSITIVE_SINGLETONS[i] == obj) {
                return i;
            }
        }
        return -1;
    }

    public long getNonePtr() {
        return getSingletonNativeWrapper(PNone.NONE);
    }

    public long getSingletonNativeWrapper(PythonAbstractObject obj) {
        int singletonNativePtrIdx = CApiContext.getSingletonNativeWrapperIdx(obj);
        if (singletonNativePtrIdx != -1) {
            long singletonNativePtr = singletonNativePtrs[singletonNativePtrIdx];
            if (CompilerDirectives.injectBranchProbability(CompilerDirectives.SLOWPATH_PROBABILITY, singletonNativePtr == UNINITIALIZED)) {
                CompilerDirectives.transferToInterpreterAndInvalidate();
                initializeSingletonNativePtrs();
                singletonNativePtr = singletonNativePtrs[singletonNativePtrIdx];
            }
            return singletonNativePtr;
        }
        return 0;
    }

    private void initializeSingletonNativePtrs() {
        CompilerAsserts.neverPartOfCompilation();
        assert getContext().getCApiState() == CApiState.INITIALIZING || getContext().getCApiState() == CApiState.INITIALIZED;
        for (int i = 0; i < singletonNativePtrs.length; i++) {
            assert isSpecialSingleton(CONTEXT_INSENSITIVE_SINGLETONS[i]);
            assert !PythonToNativeInternalNode.mapsToNull(CONTEXT_INSENSITIVE_SINGLETONS[i]);
            assert singletonNativePtrs[i] == UNINITIALIZED;
            singletonNativePtrs[i] = FirstToNativeNode.executeUncached(CONTEXT_INSENSITIVE_SINGLETONS[i], IMMORTAL_REFCNT);
            assert singletonNativePtrs[i] != NULLPTR;
            assert singletonNativePtrs[i] != UNINITIALIZED;
        }
    }

    /**
     * Deallocates all singleton wrappers (in {@link #singletonNativePtrs}) which are immortal and
     * must therefore be explicitly free'd. This releases the companions through the selected backend and does not run guest code.
     */
    private void freeSingletonNativeWrappers() {
        CompilerAsserts.neverPartOfCompilation();
        // TODO(fa): this should not require the GIL (GR-51314)
        assert getContext().ownsGil();
        for (int i = 0; i < singletonNativePtrs.length; i++) {
            long pointer = singletonNativePtrs[i];
            assert pointer == PythonObject.UNINITIALIZED || CApiTransitions.readNativeRefCount(HandlePointerConverter.pointerToStub(pointer)) == IMMORTAL_REFCNT;
            singletonNativePtrs[i] = PythonObject.NATIVE_POINTER_FREED;
            // It may be that the singleton was never used in native and there is nothing to free.
            if (pointer != PythonObject.UNINITIALIZED) {
                CApiTransitions.releaseNativeWrapper(getContext(), pointer);
            }
        }
    }

    private void freeSingletonArrays() {
        free(bytesCharacters);
        free(unicodeCharacters);
        bytesCharacters = NULLPTR;
        unicodeCharacters = NULLPTR;
    }

    /**
     * Allocates the {@code GCState} which needs to happen very early in the C API initialization
     * phase. <it>Very early</it> means it needs to happen before the first object (that takes part
     * in the GC) is sent to native. This could, e.g., be the thread-state dict that is allocated
     * when creating the {@link PThreadState native thread state}.
     */
    public long createGCState() {
        CompilerAsserts.neverPartOfCompilation();
        assert gcState == 0L;
        PythonContext.GCState state = getContext().getGcState();
        long ptr = CStructAccess.allocate(CStructs.GCState);
        CStructAccess.writeIntField(ptr, CFields.GCState__enabled, PInt.intValue(state.isEnabled()));
        CStructAccess.writeIntField(ptr, CFields.GCState__debug, state.getDebug());
        long generations = CStructAccess.getFieldPtr(ptr, CFields.GCState__generations);
        for (int i = 0; i < state.getThresholds().length; i++) {
            CStructAccess.writeStructArrayIntField(generations, i, CFields.GCGeneration__threshold, state.getThresholds()[i]);
        }
        gcState = ptr;
        return gcState;
    }

    /**
     * Fast-path method to retrieve the {@code GCState} pointer. This must only be called after
     * {@link #createGCState()} was called the first time which should happen very early during C
     * API context initialization.
     */
    public long getGCState() {
        assert gcState != 0L;
        return gcState;
    }

    /**
     * Deallocates the native {@code GCState} (pointer {@link #gcState}).
     */
    private void freeGCState() {
        CompilerAsserts.neverPartOfCompilation();
        if (gcState != 0L) {
            LOGGER.fine(String.format("Freeing GC state at 0x%x", gcState));
            NativeMemory.free(gcState);
            gcState = 0L;
        }
    }

    public Object getModuleByIndex(int i) {
        if (i < modulesByIndex.size()) {
            return modulesByIndex.get(i);
        }
        return null;
    }

    /**
     * Retrieves the C API symbol table in the fastest possible way. If there is just one instance of
     * {@link CApiContext}, it will load the table stored from the static field
     * {@link CApiContext#nativeCAPISymbolsSingleContext}. Otherwise, it will load the table from the
     * instance field {@link CApiContext#nativeCAPISymbols}.
     *
     * @param caller The requesting node (may be {@code null}). Used for the fast-path lookup of the
     *            {@link CApiContext} instance (if necessary).
     * @return The C API symbol table.
     */
    private static NativeFunctionPointer[] getNativeCAPISymbols(Node caller) {
        NativeFunctionPointer[] symbols = nativeCAPISymbolsSingleContext;
        if (symbols != null) {
            return symbols;
        }
        return PythonContext.get(caller).getCApiContext().nativeCAPISymbols;
    }

    public static boolean isIdenticalToSymbol(long ptr, NativeCAPISymbol symbol) {
        CompilerAsserts.neverPartOfCompilation();
        NativeFunctionPointer nativeSymbol = getNativeSymbol(null, symbol);
        return nativeSymbol.getAddress() == ptr;
    }

    public static NativeFunctionPointer getNativeSymbol(Node caller, NativeCAPISymbol symbol) {
        NativeFunctionPointer result = getNativeCAPISymbols(caller)[symbol.ordinal()];
        if (result == null) {
            CompilerDirectives.transferToInterpreter();
            throw CompilerDirectives.shouldNotReachHere("native C API symbol table entry is not initialized: " + symbol.getName());
        }
        return result;
    }

    private void initializeNativeCAPISymbols(NativeContext nativeContext, long nativeCAPISymbolTablePtr) {
        for (NativeCAPISymbol symbol : NativeCAPISymbol.getValues()) {
            long nativeSymbolPtr = NativeMemory.readPtrArrayElement(nativeCAPISymbolTablePtr, symbol.ordinal());
            assert nativeSymbolPtr != NULLPTR : symbol;
            nativeCAPISymbols[symbol.ordinal()] = symbol.bind(nativeContext, nativeSymbolPtr);
        }
        /*
         * Publish the native C API symbol table to the static field if following is given: (1) The
         * static field hasn't been used by another instance yet (i.e. '!used'), and (2) we are in
         * single-context mode. This initialization ensures that if
         * 'CApiContext.nativeCAPISymbolsSingleContext != null', the context is safe to use it and
         * just needs to do a null check.
         */
        synchronized (CApiContext.class) {
            if (!CApiContext.nativeCAPISymbolsSingleContextUsed && getContext().getLanguage().isSingleContext()) {
                assert CApiContext.nativeCAPISymbolsSingleContext == null;

                assert !getContext().getEnv().isPreInitialization();

                // this is the first context accessing the static C API symbol table
                CApiContext.nativeCAPISymbolsSingleContext = nativeCAPISymbols;
            } else if (CApiContext.nativeCAPISymbolsSingleContext != null) {
                assert CApiContext.nativeCAPISymbolsSingleContextUsed;
                /*
                 * In this case, this context instance is at least the second one attempting to use
                 * the static symbol table. We now clear the static field to indicate that every
                 * context instance should use its private table. If a former context already used
                 * the table and there is already compiled code, it is not necessary to invalidate
                 * the code because the table is still valid.
                 */
                CApiContext.nativeCAPISymbolsSingleContext = null;
            }
            CApiContext.nativeCAPISymbolsSingleContextUsed = true;
        }
    }

    private static void publishGraalPyTestCAPI(PythonContext context) {
        if (!context.getOption(PythonOptions.EnableDebuggingBuiltins)) {
            return;
        }
        long testCAPI = context.allocateContextMemory(CStructs.GraalPy_Test_CAPI.size());
        long[] testCAPIFunctions = {
                        PythonCextBuiltinRegistry.GraalPyPrivate_ToNative.getNativePointer(),
                        PythonCextBuiltinRegistry.GraalPyPrivate_DisableReferenceQueuePolling.getNativePointer(),
                        PythonCextBuiltinRegistry.GraalPyPrivate_EnableReferenceQueuePolling.getNativePointer(),
                        PythonCextBuiltinRegistry.GraalPyPrivate_TriggerGC.getNativePointer(),
                        getNativeSymbol(null, NativeCAPISymbol.FUN_LONG_LV_TAG).getAddress(),
                        getNativeSymbol(null, NativeCAPISymbol.FUN_GRAALPY_PRIVATE_LOG_IMPL).getAddress(),
        };
        NativeMemory.writePtrArrayElements(testCAPI, 0, testCAPIFunctions, 0, testCAPIFunctions.length);

        long name = context.stringToNativeUtf8Bytes(T_GRAALPY_TEST_CAPI_NAME, true);
        PyCapsule capsule = PFactory.createCapsuleNativeName(context.getLanguage(), testCAPI, name);
        context.lookupBuiltinModule(T___GRAALPYTHON__).setAttribute(T_GRAALPY_TEST_CAPI, capsule);
    }

    public static long getNativeCAPIMetadataPointer(Node caller) {
        return PythonContext.get(caller).getCApiContext().nativeCAPIMetadataPtr;
    }

    @SuppressWarnings("unused")
    public void trackObject(long ptr, PFrame.Reference curFrame, TruffleString clazzName) {
        // TODO(fa): implement tracking of container objects for cycle detection
    }

    @SuppressWarnings("unused")
    public void untrackObject(long ptr, PFrame.Reference curFrame, TruffleString clazzName) {
        // TODO(fa): implement untracking of container objects
    }

    private static final class BackgroundGCTask extends PythonSystemThreadTask {

        private BackgroundGCTask(PythonContext context) {
            super("Python GC", LOGGER);
            this.ctx = new WeakReference<>(context);
            this.rssInterval = context.getOption(PythonOptions.BackgroundGCTaskInterval);
            this.gcGrowthThreshold = context.getOption(PythonOptions.BackgroundGCTaskThreshold) / (double) 100;
            this.gcRSSMinimum = context.getOption(PythonOptions.BackgroundGCTaskMinimum);
        }

        NativeFunctionPointer nativeSymbol = null;

        long currentRSS = -1;
        long previousRSS = -1;
        int previousWeakrefCount = -1;

        final WeakReference<PythonContext> ctx;

        // RSS monitor interval in ms
        final int rssInterval;
        /**
         * Resources percentage increase between System.gc() calls. Low percentage will trigger
         * System.gc() more often which can cause unnecessary overhead.
         *
         * <ul>
         * Based on the {@code huggingface} example:
         * <li>less than 30%: max RSS ~22GB (>200 second per iteration)</li>
         * <li>30%: max RSS ~24GB (~150 second per iteration)</li>
         * <li>larger than 30%: max RSS ~38GB (~140 second per iteration)</li>
         * </ul>
         *
         * <pre>
         */
        final double gcGrowthThreshold;

        /**
         * RSS minimum memory (in megabytes) start calling System.gc(). Default is 4GB.
         */
        final double gcRSSMinimum;

        Long getCurrentRSS() {
            if (nativeSymbol == null) {
                nativeSymbol = CApiContext.getNativeSymbol(null, NativeCAPISymbol.FUN_GET_CURRENT_RSS);
            }
            Long rss = 0L;
            try {
                rss = ExternalFunctionInvoker.invokeGET_CURRENT_RSS(nativeSymbol.getAddress());
            } catch (Throwable ignored) {
            }
            return rss;
        }

        @Override
        protected void doRun() {
            Node location = getSafepointLocation();
            if (location == null) {
                return;
            }
            while (true) {
                TruffleSafepoint.setBlockedThreadInterruptible(location, Thread::sleep, rssInterval);
                perform();
            }
        }

        private Node getSafepointLocation() {
            PythonContext context = ctx.get();
            if (context == null) {
                return null;
            }
            return context.getLanguage().unavailableSafepointLocation;
        }

        private void perform() {
            PythonContext context = ctx.get();
            if (context == null) {
                return;
            }

            long rss = currentRSS = getCurrentRSS();
            if (rss == 0) {
                LOGGER.finer("We are unable to get resident set size (RSS) from the system. " +
                                "We will skip the java collection routine.");
                Thread.currentThread().interrupt();
                return;
            }

            // reset RSS baseline
            if (rss < this.previousRSS || this.previousRSS == -1) {
                this.previousRSS = rss;
                return;
            }

            // skip GC if no new native weakrefs have been created.
            int currentWeakrefCount = context.handleContext.nativeLookup.size();
            if (currentWeakrefCount < this.previousWeakrefCount || this.previousWeakrefCount == -1) {
                this.previousWeakrefCount = currentWeakrefCount;
                return;
            }

            double ratio = ((currentWeakrefCount - this.previousWeakrefCount) / (double) Math.max(1, this.previousWeakrefCount));
            if (rss < gcRSSMinimum && ratio < gcGrowthThreshold) {
                return;
            }

            ratio = ((rss - this.previousRSS) / (double) this.previousRSS);
            if (ratio >= gcGrowthThreshold) {
                this.previousWeakrefCount = currentWeakrefCount;

                long start = System.nanoTime();
                PythonUtils.forceFullGC();
                long gcTime = (System.nanoTime() - start) / 1000000;

                if (LOGGER.isLoggable(Level.FINER)) {
                    LOGGER.info(PythonUtils.formatJString("Background GC Task -- GC [%d ms] RSS [%d MB]->[%d MB](%.1f%%)",
                                    gcTime, previousRSS, rss, ratio * 100));
                }
                /*
                 * cap the previous RSS increase to GC_RSS_THRESHOLD. If the ratio is much larger
                 * than GC_RSS_THRESHOLD, then we should do GC more frequently. Though, if we get a
                 * lower RSS in subsequent runs, the lower RSS will be set as previous RSS (see
                 * above).
                 *
                 * Note: Resident Set Size (RSS) in the system isn't always an accurate indication
                 * of used memory but rather a combination of anonymous memory (RssAnon), file
                 * mappings (RssFile) and shmem memory (RssShmem). GC can only reduce RssAnon while
                 * RssFile is managed by the operating system which doesn't go down easily.
                 */
                this.previousRSS += (long) (this.previousRSS * gcGrowthThreshold);
            }
        }
    }

    private static final class ReferenceQueueWatcherTask implements Runnable {
        private final WeakReference<PythonContext> contextRef;

        private ReferenceQueueWatcherTask(PythonContext context) {
            contextRef = new WeakReference<>(context);
        }

        @Override
        public void run() {
            PythonContext context = contextRef.get();
            if (context == null) {
                return;
            }
            HandleContext handleContext = context.handleContext;
            try {
                while (handleContext.referenceQueueCoordinator.beginWatcherRemove()) {
                    Reference<?> reference = handleContext.referenceQueueCoordinator.blockingRemove(handleContext.referenceQueue);
                    handleContext.referenceQueueCoordinator.endWatcherRemove(reference);
                }
            } finally {
                handleContext.referenceQueueCoordinator.stopped();
            }
        }
    }

    @TruffleBoundary
    public long getCurrentRSS() {
        if (backgroundGCTaskThread != null && backgroundGCTaskThread.isAlive()) {
            long rss = gcTask.currentRSS;
            if (rss == -1) {
                try {
                    // in case it just started
                    Thread.sleep(gcTask.rssInterval);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
                rss = gcTask.currentRSS;
            }
            return rss;
        }
        return 0L;
    }

    @SuppressFBWarnings(value = "NP_NULL_ON_SOME_PATH") // context.get() is never null here
    void runBackgroundGCTask(PythonContext context) {
        CompilerAsserts.neverPartOfCompilation();
        if (context.getEnv().isPreInitialization() //
                        || context.getOption(PythonOptions.NoAsyncActions) //
                        || !PythonOptions.AUTOMATIC_ASYNC_ACTIONS //
                        || !context.getOption(PythonOptions.BackgroundGCTask)) {
            return;
        }
        backgroundGCTaskThread = context.createSystemThread(gcTask);
        backgroundGCTaskThread.start();
    }

    void runReferenceQueueWatcher(PythonContext context) {
        CompilerAsserts.neverPartOfCompilation();
        if (context.getEnv().isPreInitialization() || context.getOption(PythonOptions.NoAsyncActions) || !PythonOptions.AUTOMATIC_ASYNC_ACTIONS) {
            return;
        }
        Thread thread = context.getEnv().createSystemThread(referenceQueueWatcherTask, context.getThreadGroup());
        thread.setName("C API reference queue watcher");
        /*
         * The watcher runs without an entered context, so it cannot use a logger obtained through
         * TruffleLogger.getLogger. Env.getLogger returns a context-bound logger that is safe to use
         * from such a system thread.
         */
        TruffleLogger logger = context.getEnv().getLogger(LOGGER_CAPI_NAME + "." + ReferenceQueueCoordinator.class.getSimpleName());
        context.handleContext.referenceQueueCoordinator.start(thread, logger);
    }

    private void stopReferenceQueueWatcher(PythonContext context) {
        context.handleContext.referenceQueueCoordinator.stop();
    }

    /**
     * Stops system threads that must not outlive the polyglot context. This must not run guest
     * code: context disposal is still performed if cancellation interrupts finalization.
     */
    public void dispose() {
        stopReferenceQueueWatcher(getContext());
    }

    /**
     * This represents whether the current process has already loaded an instance of the native CAPI
     * extensions - this can only be loaded globally once per process or in isolation multiple
     * times.
     */
    private static final AtomicInteger nativeCAPILoaded = new AtomicInteger();
    private static final byte NO_NATIVE_CONTEXT = 0;
    private static final byte ISOLATED_NATIVE_CONTEXT = 1;
    private static final byte GLOBAL_NATIVE_CONTEXT = 2;

    private Runnable nativeFinalizerRunnable;
    private Thread nativeFinalizerShutdownHook;
    private final ThreadLocal<Object> attachedThreadPreviousContext = new ThreadLocal<>();

    private static final NativeSignature ATTACH_NATIVE_THREAD_SIGNATURE = NativeSignature.create(NativeSimpleType.SINT32);
    private static final NativeSignature DETACH_NATIVE_THREAD_SIGNATURE = NativeSignature.create(NativeSimpleType.VOID);
    @CApiConstant //
    private static final int GRAALPY_ATTACH_NATIVE_FAILED = -1;
    @CApiConstant //
    private static final int GRAALPY_ATTACH_NATIVE_OWNED = 1;
    @CApiConstant //
    private static final int GRAALPY_ATTACH_NATIVE_FOREIGN = 2;
    private static final MethodHandle HANDLE_ATTACH_NATIVE_THREAD;
    private static final MethodHandle HANDLE_DETACH_NATIVE_THREAD;

    static {
        try {
            HANDLE_ATTACH_NATIVE_THREAD = MethodHandles.lookup().findVirtual(CApiContext.class, "attachNativeThread",
                            MethodType.methodType(int.class));
            HANDLE_DETACH_NATIVE_THREAD = MethodHandles.lookup().findVirtual(CApiContext.class, "detachNativeThread",
                            MethodType.methodType(void.class));
        } catch (NoSuchMethodException | IllegalAccessException e) {
            throw new RuntimeException(e);
        }
    }

    /**
     * Called from native threads before using the C API. Returns
     * {@link #GRAALPY_ATTACH_NATIVE_OWNED} if this method entered the context and a matching
     * {@link #detachNativeThread()} is required, {@link #GRAALPY_ATTACH_NATIVE_FOREIGN} if the
     * context was already active on this thread from Truffle/Java/Python, and
     * {@link #GRAALPY_ATTACH_NATIVE_FAILED} if entering failed.
     */
    @CApiUpcallTarget
    private int attachNativeThread() {
        CompilerAsserts.neverPartOfCompilation();
        PythonContext context = getContext();
        TruffleContext truffleContext = context.getEnv().getContext();
        if (truffleContext.isActive()) {
            return GRAALPY_ATTACH_NATIVE_FOREIGN;
        }
        try {
            Object previousContext = truffleContext.enter(null);
            try {
                // Re-entering a still-alive thread reuses its ContextThreadLocal without calling
                // PythonLanguage.initializeThread again. Restore state disposed by the last detach.
                if (context.getThreadState(context.getLanguage()).isUnused()) {
                    context.attachThread(Thread.currentThread(), context.getLanguage().getThreadStateLocal());
                }
                attachedThreadPreviousContext.set(previousContext);
                return GRAALPY_ATTACH_NATIVE_OWNED;
            } catch (Throwable t) {
                truffleContext.leave(null, previousContext);
                throw t;
            }
        } catch (Throwable t) {
            LOGGER.severe("could not attach native thread to polyglot context: " + t.getMessage());
            return GRAALPY_ATTACH_NATIVE_FAILED;
        }
    }

    /**
     * Called from native immediately before detaching a thread that was previously attached by
     * {@link #attachNativeThread()}.
     */
    @CApiUpcallTarget
    private void detachNativeThread() {
        CompilerAsserts.neverPartOfCompilation();
        Object previousContext = attachedThreadPreviousContext.get();
        attachedThreadPreviousContext.remove();
        getContext().getEnv().getContext().leave(null, previousContext);
    }

    @TruffleBoundary
    public static CApiContext ensureCapiWasLoaded(String reason) {
        try {
            return CApiContext.ensureCapiWasLoaded(null, PythonContext.get(null), T_EMPTY_STRING, T_EMPTY_STRING, reason);
        } catch (Exception e) {
            throw CompilerDirectives.shouldNotReachHere(e);
        }
    }

    @TruffleBoundary
    public static CApiContext ensureCapiWasLoaded(Node node, PythonContext context, TruffleString name, TruffleString path) throws IOException, ImportException, ApiInitException {
        return ensureCapiWasLoaded(node, context, name, path, null);
    }

    @TruffleBoundary
    @SuppressWarnings("try")
    public static CApiContext ensureCapiWasLoaded(Node node, PythonContext context, TruffleString name, TruffleString path, String reason) throws IOException, ImportException, ApiInitException {
        assert PythonContext.get(null).ownsGil(); // unsafe lazy initialization
        // The initialization may run Python code (e.g., module import in
        // GraalPyPrivate_InitBuiltinTypesAndStructs), so just holding the GIL is not enough
        if (context.getCApiState() != PythonContext.CApiState.INITIALIZED) {

            // We import those modules ahead of the initialization without the initialization lock
            // to avoid deadlocks. We would have imported them in the initialization anyway, this
            // way we can just simply look up already imported modules during the initialization
            // without running the complex import machinery and risking a deadlock
            AbstractImportNode.importModule(toTruffleStringUncached("datetime"));
            AbstractImportNode.importModule(toTruffleStringUncached("types"));

            ReentrantLock initLock = context.getcApiInitializationLock();
            try (GilNode.UncachedRelease ignored = GilNode.uncachedRelease()) {
                TruffleSafepoint.setBlockedThreadInterruptible(node, ReentrantLock::lockInterruptibly, initLock);
            }
            try {
                PythonContext.CApiState state = context.getCApiState();
                if (state == PythonContext.CApiState.INITIALIZED || state == PythonContext.CApiState.INITIALIZING) {
                    return context.getCApiContext();
                }
                if (state == PythonContext.CApiState.CANNOT_IMPORT) {
                    throw new ImportException(null, name, path, C_API_UNSUPPORTED);
                }
                if (state == PythonContext.CApiState.FAILED) {
                    throw new ApiInitException(toTruffleStringUncached("The C API initialization has previously failed."));
                }

                assert state == PythonContext.CApiState.UNINITIALIZED : state;
                // loadCApi must set C API context half-way through its execution so that it can
                // run internal Java code that needs C API context
                TruffleSafepoint safepoint = TruffleSafepoint.getCurrent();
                boolean prevAllowSideEffects = safepoint.setAllowSideEffects(false);
                try {
                    CApiContext cApiContext = loadCApi(node, context, name, path, reason);
                    PinnedGraalPyObject.verifyNativeLayout();
                    assert context.getCApiState() == PythonContext.CApiState.INITIALIZING;
                    initializeThreadStateCurrentForAttachedThreads(context);
                    CApiTransitions.initializeReferenceQueuePolling(context.handleContext);
                    context.runCApiHooks();
                    context.setCApiState(PythonContext.CApiState.INITIALIZED); // volatile write
                    try {
                        cApiContext.runReferenceQueueWatcher(context);
                        cApiContext.runBackgroundGCTask(context);
                    } catch (RuntimeException e) {
                        // This can happen when other languages restrict multithreading.
                        LOGGER.warning(() -> "didn't start a C API background task due to: " + e.getMessage());
                    }
                } catch (ImportException e) {
                    context.setCApiState(PythonContext.CApiState.CANNOT_IMPORT);
                    throw e;
                } catch (Throwable t) {
                    context.setCApiState(PythonContext.CApiState.FAILED);
                    throw t;
                } finally {
                    safepoint.setAllowSideEffects(prevAllowSideEffects);
                }
            } finally {
                initLock.unlock();
            }
        }
        return context.getCApiContext();
    }

    private static void initializeThreadStateCurrentForAttachedThreads(PythonContext context) {
        Thread[] threads = getOtherAliveAttachedThreads(context);
        if (threads.length == 0) {
            return;
        }
        ThreadLocalAction action = new ThreadLocalAction(true, false) {
            @Override
            protected void perform(ThreadLocalAction.Access access) {
                context.initializeNativeThreadState();
            }
        };
        context.getEnv().submitThreadLocal(threads, action);
    }

    private static Thread[] getOtherAliveAttachedThreads(PythonContext context) {
        Thread currentThread = Thread.currentThread();
        ArrayList<Thread> threads = new ArrayList<>();
        for (Thread thread : context.getThreads()) {
            if (thread != currentThread && thread.isAlive()) {
                threads.add(thread);
            }
        }
        return threads.toArray(Thread[]::new);
    }

    private static CApiContext loadCApi(Node node, PythonContext context, TruffleString name, TruffleString path, String reason) throws IOException, ImportException, ApiInitException {
        Env env = context.getEnv();

        TruffleFile homePath = env.getInternalTruffleFile(context.getCAPIHome().toJavaStringUncached());
        // e.g. "libpython-native.so"
        String libName = PythonContext.getSupportLibName("python-native");
        final TruffleFile capiFile = homePath.resolve(libName).getCanonicalFile();
        try {
            if (PythonContext.isCurrentThreadVirtual()) {
                throw new ApiInitException(ErrorMessages.NATIVE_EXTENSIONS_VIRTUAL_THREAD);
            }
            // Check this before marking the API as loaded so that we don't get a different error
            // the second time a C import is attempted
            if (!NativeAccessSupport.isAvailable()) {
                throw new ImportException(null, name, path, toTruffleStringUncached(NativeContext.UNAVAILABLE));
            }
            boolean useNative = true;
            boolean isolateNative = PythonOptions.IsolateNativeModules.getValue(env.getOptions());
            final NativeLibraryLocator loc;
            if (!isolateNative) {
                useNative = nativeCAPILoaded.compareAndSet(NO_NATIVE_CONTEXT, GLOBAL_NATIVE_CONTEXT);
            } else {
                useNative = nativeCAPILoaded.compareAndSet(NO_NATIVE_CONTEXT, ISOLATED_NATIVE_CONTEXT) || nativeCAPILoaded.get() == ISOLATED_NATIVE_CONTEXT;
            }
            if (!useNative) {
                String actualReason = "initialize native extensions support";
                if (reason != null) {
                    actualReason = reason;
                } else if (name != null && path != null) {
                    actualReason = String.format("load a native module '%s' from path '%s'", name.toJavaStringUncached(), path.toJavaStringUncached());
                }
                throw new ApiInitException(toTruffleStringUncached(
                                String.format("Option python.IsolateNativeModules is set to 'false' and a second GraalPy context attempted to %s. " +
                                                "At least one context in this process runs with 'IsolateNativeModules' set to false. " +
                                                "Depending on the order of context creation, this means some contexts in the process " +
                                                "cannot use native module.", actualReason)));
            }
            loc = new NativeLibraryLocator(context, capiFile, isolateNative);
            int dlopenFlags = isolateNative ? PosixConstants.RTLD_LOCAL.value : PosixConstants.RTLD_GLOBAL.value;
            LOGGER.config(() -> "loading CAPI from " + loc.getCapiLibrary() + " as native");
            NativeContext nativeContext = context.ensureNativeContext();
            NativeLibrary capiLibrary = nativeContext.loadLibrary(loc.getCapiLibrary(), dlopenFlags);
            long initFunction = capiLibrary.lookupSymbol("initialize_graal_capi");
            long nativeCAPISymbolTablePtr = capiLibrary.lookupSymbol("GraalPy_CAPI_HELPERS");
            long nativeCAPIMetadataPtr = capiLibrary.lookupSymbol("GraalPy_CAPI_METADATA");
            CApiContext cApiContext = new CApiContext(context, capiLibrary, loc);
            cApiContext.nativeCAPIMetadataPtr = nativeCAPIMetadataPtr;
            cApiContext.initializeNativeCAPISymbols(nativeContext, nativeCAPISymbolTablePtr);
            context.setCApiContext(cApiContext);
            publishGraalPyTestCAPI(context);
            context.setCApiState(PythonContext.CApiState.INITIALIZING);

            /*
             * The GC state needs to be created before the first managed object is sent to native.
             * This is because the native object stub could take part in GC and will then already
             * require the GC state.
             */
            long gcState = cApiContext.createGCState();
            PythonThreadState currentThreadState = context.getThreadState(context.getLanguage());
            long nativeThreadState = PThreadState.getOrCreateNativeThreadState(currentThreadState);
            long attachNativeThread = cApiContext.registerClosure("attachNativeThread", ATTACH_NATIVE_THREAD_SIGNATURE,
                            HANDLE_ATTACH_NATIVE_THREAD.bindTo(cApiContext), "attachNativeThread", cApiContext);
            long detachNativeThread = cApiContext.registerClosure("detachNativeThread", DETACH_NATIVE_THREAD_SIGNATURE,
                            HANDLE_DETACH_NATIVE_THREAD.bindTo(cApiContext), "detachNativeThread", cApiContext);

            long builtinArrayPtr = NativeMemory.mallocPtrArray(PythonCextBuiltinRegistry.builtins.length);
            try {
                for (int id = 0; id < PythonCextBuiltinRegistry.builtins.length; id++) {
                    CApiBuiltinExecutable builtin = PythonCextBuiltinRegistry.builtins[id];
                    NativeMemory.writePtrArrayElement(builtinArrayPtr, id, builtin.getNativePointer());
                }
                long nativeThreadLocalVarPointer = ExternalFunctionInvoker.invokeCAPIINIT(null, TIMING_INVOKE_CAPI_INIT, nativeContext, BoundaryCallData.getUncached(),
                                context.getThreadState(context.getLanguage()),
                                ExternalFunctionSignature.CAPIINIT.bind(nativeContext, initFunction), builtinArrayPtr,
                                gcState, nativeThreadState, attachNativeThread, detachNativeThread);
                assert nativeThreadLocalVarPointer != NULLPTR;
                currentThreadState.setNativeThreadLocalVarPointer(nativeThreadLocalVarPointer);
            } finally {
                NativeMemory.free(builtinArrayPtr);
            }
            CApiTransitions.initializeThreadStateDeallocatingOffsets();

            assert !PythonOptions.detailedAssertionsEnabled() || PythonCApiAssertions.assertBuiltins(capiLibrary);
            cApiContext.pyDateTimeCAPICapsule = PyDateTimeCAPIWrapper.initWrapper(context, cApiContext);

            /*
             * C++ libraries sometimes declare global objects that have destructors that call
             * Py_DECREF. Those destructors are then called during native shutdown, which is after
             * the JVM/SVM shut down and the upcall would segfault. This finalizer code rebinds
             * reference operations to native no-ops that don't upcall. In normal scenarios we call
             * it during context exit, but when the VM is terminated by a signal, the context exit
             * is skipped. For that case we set up the shutdown hook.
             */
            long finalizeFunction = getNativeSymbol(null, NativeCAPISymbol.FUN_GET_FINALIZE_CAPI_POINTER).getAddress();
            long finalizingPointer = ExternalFunctionInvoker.invokeGETFINALIZECAPIPOINTER(null, TIMING_INVOKE_GET_FINALIZE_CAPI_POINTER, nativeContext, BoundaryCallData.getUncached(),
                            context.getThreadState(context.getLanguage()), ExternalFunctionSignature.GETFINALIZECAPIPOINTER.bind(nativeContext, finalizeFunction));
            try {
                cApiContext.addNativeFinalizer(context, finalizingPointer);
            } catch (RuntimeException e) {
                // This can happen when other languages restrict multithreading
                LOGGER.warning(() -> "didn't register a native finalizer due to: " + e.getMessage());
            }

            return cApiContext;
        } catch (PException e) {
            /*
             * Python exceptions that occur during the C API initialization are just passed through
             */
            throw e;
        } catch (UnsupportedOperationException e) {
            assert e.getMessage() != null : "We missed an UnsupportedOperationException that might occur during C API initialization";
            throw new ImportException(null, name, path, toTruffleStringUncached(e.getMessage()));
        } catch (NativeLibraryLoadException e) {
            if (!context.isNativeAccessAllowed()) {
                throw new ImportException(null, name, path, ErrorMessages.NATIVE_ACCESS_NOT_ALLOWED);
            }
            throw new ApiInitException(ErrorMessages.CANNOT_LOAD, libName, e.getMessage());
        } catch (RuntimeException e) {
            // we cannot really check if we truly need native access, so
            // when the abi contains "managed" we assume we do not
            if (!libName.contains("managed") && !context.isNativeAccessAllowed()) {
                throw new ImportException(null, name, path, ErrorMessages.NATIVE_ACCESS_NOT_ALLOWED);
            }
            throw new ApiInitException(e);
        }
    }

    private static final Set<String> C_EXT_SUPPORTED_LIST = Set.of(
                    // Stdlib modules are considered supported
                    "_cpython_sre",
                    "_cpython_unicodedata",
                    "_sha3",
                    "_sqlite3",
                    "termios",
                    "pyexpat");

    /**
     * This method loads a C extension module (C API) and will initialize the corresponding native
     * contexts if necessary.
     *
     * @param location The node that's requesting this operation. This is required for reporting
     *            correct source code location in case exceptions occur.
     * @param context The Python context object.
     * @param spec The name and path of the module (also containing the original module spec
     *            object).
     * @return A Python module.
     * @throws IOException If the specified file cannot be loaded.
     * @throws ApiInitException If the corresponding native context could not be initialized.
     * @throws ImportException If an exception occurred during C extension initialization.
     */
    @TruffleBoundary
    public static Object loadCExtModule(Node location, PythonContext context, ModuleSpec spec)
                    throws IOException, ApiInitException, ImportException {
        if (getLogger(CApiContext.class).isLoggable(Level.WARNING) && context.getOption(PythonOptions.WarnExperimentalFeatures)) {
            if (!C_EXT_SUPPORTED_LIST.contains(spec.name.toJavaStringUncached())) {
                String message = "Loading C extension module %s from '%s'. Support for the Python C API is considered experimental.";
                if (!(boolean) context.getOption(PythonOptions.RunViaLauncher)) {
                    message += " See https://www.graalvm.org/latest/reference-manual/python/Native-Extensions/#embedding-limitations for the limitations. " +
                                    "You can suppress this warning by setting the context option 'python.WarnExperimentalFeatures' to 'false'.";
                }
                getLogger(CApiContext.class).warning(message.formatted(spec.name, spec.path));
            }
        }

        // we always need to load the CPython C API
        CApiContext cApiContext = CApiContext.ensureCapiWasLoaded(location, context, spec.name, spec.path);
        NativeLibrary library;

        TruffleFile realPath = context.getPublicTruffleFileRelaxed(spec.path.toJavaStringUncached(), context.getExtensionSuffix().toJavaStringUncached()).getCanonicalFile();
        String loadPath = cApiContext.nativeLibraryLocator.resolve(context, realPath);
        getLogger(CApiContext.class).config(String.format("loading module %s (real path: %s) as native", spec.path, loadPath));
        int dlopenFlags = context.getDlopenFlags();
        if (context.getOption(PythonOptions.IsolateNativeModules)) {
            if ((dlopenFlags & PosixConstants.RTLD_GLOBAL.value) != 0) {
                getLogger(CApiContext.class).warning("The IsolateNativeModules option was specified, but the dlopen flags were set to include RTLD_GLOBAL " +
                                "(likely via some call to sys.setdlopenflags). This will probably lead to broken isolation and possibly incorrect results and crashing. " +
                                "You can patch sys.setdlopenflags to trace callers and/or prevent setting the RTLD_GLOBAL flags. " +
                                "See https://www.graalvm.org/latest/reference-manual/python/Native-Extensions for more details.");
            }
            dlopenFlags |= PosixConstants.RTLD_LOCAL.value;
        }

        String format = String.format(COULD_NOT_LOAD_MODULE_FORMAT, spec.path, realPath);
        try {
            library = context.ensureNativeContext().loadLibrary(loadPath, dlopenFlags);
        } catch (PException e) {
            throw e;
        } catch (NativeLibraryLoadException e) {
            if (!realPath.exists() && realPath.toString().contains("org.graalvm.python.vfsx")) {
                getLogger(CApiContext.class).severe(format);
            }
            throw new ImportException(null, spec.name, spec.path, ErrorMessages.CANNOT_LOAD, spec.path, e.getMessage());
        } catch (AbstractTruffleException e) {
            if (!realPath.exists() && realPath.toString().contains("org.graalvm.python.vfsx")) {
                // file does not exist and it is from VirtualFileSystem
                // => we probably failed to extract it due to unconventional libs location
                getLogger(CApiContext.class).severe(format);

            }

            throw new ImportException(CApiContext.wrapJavaException(e, location), spec.name, spec.path, ErrorMessages.CANNOT_LOAD_M, spec.path, e);
        }
        return cApiContext.loadCApiModule(location, library, spec);
    }

    /**
     * Registers a VM shutdown hook, that sets {@code graalpy_finalizing} variable to let the C side
     * know that it's not safe to do upcalls and that native wrappers might have been deallocated.
     * We need to do it in a VM shutdown hook to make sure C atexit won't crash even if our context
     * finalization didn't run.
     *
     * The memory of the shared library may have been re-used if the GraalPy context was shut down
     * (cleanly or not), the sources were collected, and native library unloading triggered a
     * dlclose that dropped the refcount of the python-native library to 0. We leak 1
     * byte of memory and this shutdown hook for each context that ever initialized the C API.
     */
    private void addNativeFinalizer(PythonContext context, long finalizingPointer) {
        final Unsafe unsafe = context.getUnsafe();
        if (finalizingPointer != 0L) {
            // We are writing off heap memory and registering a VM shutdown hook, there is no
            // point in creating this thread via Truffle sandbox at this point
            nativeFinalizerRunnable = () -> unsafe.putByte(finalizingPointer, (byte) 1);
            context.registerAtexitHook((c) -> nativeFinalizerRunnable.run());
            nativeFinalizerShutdownHook = new Thread(nativeFinalizerRunnable);
            Runtime.getRuntime().addShutdownHook(nativeFinalizerShutdownHook);
        }
    }

    /**
     * This method is called to exit the context assuming a
     * {@link com.oracle.truffle.api.TruffleLanguage.ExitMode#NATURAL natural exit}. This means, it
     * is allowed to run guest code. Hence, we deallocate any reachable native object here since
     * they may have custom {@code tp_dealloc} functions.
     */
    @SuppressWarnings("try")
    public void exitCApiContext() {
        CompilerAsserts.neverPartOfCompilation();
        /*
         * Deallocating native storages and objects may run arbitrary guest code. So, we need to
         * ensure that the GIL is held.
         */
        try (GilNode.UncachedAcquire ignored = GilNode.uncachedAcquire()) {
            PythonContext context = getContext();
            /*
             * Polling the native reference queue is the only task we can do here because
             * deallocating objects may run arbitrary guest code that can again call into the
             * interpreter.
             */
            drainReferenceQueueNow(context);
            CApiTransitions.deallocateNativeWeakRefs(context);
        }
    }

    @SuppressWarnings("try")
    public void finalizeCApi(boolean cancelling) {
        CompilerAsserts.neverPartOfCompilation();
        PythonContext context = getContext();
        HandleContext handleContext = context.handleContext;
        /*
         * Cancellation skips the context's atexit hooks, so mark the C API as finalizing here as
         * well. This must happen before any native wrappers are freed while other threads may still
         * be running native code.
         */
        if (nativeFinalizerRunnable != null) {
            nativeFinalizerRunnable.run();
        }
        stopReferenceQueueWatcher(context);
        if (backgroundGCTaskThread != null && backgroundGCTaskThread.isAlive()) {
            context.killSystemThread(backgroundGCTaskThread);
            try {
                backgroundGCTaskThread.join(10);
            } catch (InterruptedException e) {
                LOGGER.finest("got interrupt while joining GC thread before cleaning up C API state");
            }
            backgroundGCTaskThread = null;
        }

        /*
         * Disable reference queue polling because during finalization, we will free any known
         * allocated resources (e.g. native object stubs). Calling
         * 'CApiTransitions.pollReferenceQueue' could then lead to a double-free.
         */
        CApiTransitions.disableReferenceQueuePollingPermanently(handleContext);

        TruffleSafepoint sp = TruffleSafepoint.getCurrent();
        boolean prev = sp.setAllowActions(false);
        try {
            // TODO(fa): remove GIL acquisition (GR-51314)
            try (GilNode.UncachedAcquire ignored = GilNode.uncachedAcquire()) {
                /*
                 * First we want to free all replacements for which we have to call tp_dealloc,
                 * while all our stubs are still available for the tp_dealloc code to run. Since
                 * tp_dealloc may run arbitrary user code, we must not do that if the context was
                 * canceled.
                 */
                if (!cancelling) {
                    CApiTransitions.deallocNativeReplacements(context, handleContext);
                }
                // The singletons can be freed now
                freeSingletonNativeWrappers();
                // Thread-state singleton fields point to handle-table stubs. Clear those roots
                // before the generic native stub cleanup below frees the stubs.
                context.clearNativeThreadStateSingletons();
                // Now we can clear all native memory that was simply allocated from Java. This
                // must be done after the singleton wrappers were cleared because they might
                // also end up in the lookup table and may otherwise be double-freed.
                NativeCompanions.get().freeAll(context);
                CApiTransitions.freeNativeReplacementStructs(context, handleContext);
                CApiTransitions.freeNativeStorages(handleContext);
                freeSingletonArrays();
            }
            if (pyDateTimeCAPICapsule != null) {
                PyDateTimeCAPIWrapper.destroyWrapper(pyDateTimeCAPICapsule);
            }
            // free all allocated PyMethodDef structures
            for (Long pyMethodDefPointer : methodDefinitions.values()) {
                PyMethodDefHelper.free(pyMethodDefPointer);
            }
        } finally {
            sp.setAllowActions(prev);
        }
        if (nativeFinalizerShutdownHook != null) {
            try {
                Runtime.getRuntime().removeShutdownHook(nativeFinalizerShutdownHook);
            } catch (IllegalStateException e) {
                // Shutdown already in progress, let it do the finalization then
            }
        }
        pyCFunctionWrappers.clear();
        freeGCState();
        /*
         * If the static symbol table is not null, then it is guaranteed that this context instance
         * was the exclusive user of it. We can now reset the state such that other contexts created
         * after this can use it.
         */
        synchronized (CApiContext.class) {
            if (nativeCAPISymbolsSingleContext != null) {
                nativeCAPISymbolsSingleContext = null;
                nativeCAPISymbolsSingleContextUsed = false;
            }
        }

        if (nativeLibraryLocator != null) {
            nativeLibraryLocator.close();
        }
    }

    public Object loadCApiModule(Node node, NativeLibrary sharedLibrary, ModuleSpec spec) throws ImportException {
        CompilerAsserts.neverPartOfCompilation();
        if (context.getOption(PythonOptions.EnableAbi3t)) {
            TruffleString modExportFuncName = spec.getModExecFunctionName();
            long modExportFunc = sharedLibrary.lookupOptionalSymbol(modExportFuncName.toJavaStringUncached());
            if (modExportFunc != NULLPTR) {
                return loadCApiModuleFromPyModExport(node, modExportFunc, spec);
            }
        }
        return loadCApiModuleFromPyInit(node, sharedLibrary, spec.getInitFunctionName(), spec);
    }

    private Object loadCApiModuleFromPyInit(Node node, NativeLibrary sharedLibrary, TruffleString initFuncName, ModuleSpec spec) throws ImportException {
        CompilerAsserts.neverPartOfCompilation();
        long pyinitFunc = sharedLibrary.lookupOptionalSymbol(initFuncName.toJavaStringUncached());
        if (pyinitFunc == NULLPTR) {
            throw new ImportException(null, spec.name, spec.path, ErrorMessages.NO_FUNCTION_FOUND, "", initFuncName, spec.path);
        }
        NativeContext nativeContext = context.ensureNativeContext();
        long nativeResult = ExternalFunctionInvoker.invokeMODINIT(null, TIMING_INVOKE_MODULE_INIT, nativeContext, BoundaryCallData.getUncached(), context.getThreadState(context.getLanguage()),
                        ExternalFunctionSignature.MODINIT.bind(nativeContext, pyinitFunc));

        Object result = PyObjectCheckFunctionResultNodeGen.getUncached().execute(context, initFuncName, NativeToPythonInternalNode.executeUncached(nativeResult, false));
        if (!(result instanceof PythonModule module)) {
            // Multi-phase extension module initialization

            /*
             * See 'importdl.c: _PyImport_LoadDynamicModuleWithSpec' before
             * 'PyModule_FromDefAndSpec' is called. The 'PyModule_FromDefAndSpec' would initialize
             * the module def as Python object but before that, CPython explicitly checks if the
             * init function did this initialization by calling 'PyModuleDef_Init' on it. So, we
             * must do it here because 'CreateModuleNode' should just ignore this case.
             */
            Object clazz = GetClassNode.executeUncached(result);
            if (clazz == PNone.NO_VALUE) {
                throw PRaiseNode.raiseStatic(node, PythonBuiltinClassType.SystemError, ErrorMessages.INIT_FUNC_RETURNED_UNINT_OBJ, initFuncName);
            }

            return CExtNodes.createModuleFromDefAndSpec(node, this, spec, nativeResult);
        } else {
            // see: 'import.c: _PyImport_FixupExtensionObject'
            module.setAttribute(T___FILE__, spec.path);
            // add to 'sys.modules'
            PDict sysModules = context.getSysModules();
            sysModules.setItem(spec.name, result);

            // _PyState_AddModule
            long moduleDef = module.getNativeModuleDef();
            int mIndex = PythonUtils.toIntError(readLongField(moduleDef, CFields.PyModuleDef_Base__m_index));
            while (modulesByIndex.size() <= mIndex) {
                modulesByIndex.add(null);
            }
            modulesByIndex.set(mIndex, module);

            // add to 'import.c: extensions'
            extensions.put(Pair.create(spec.path, spec.name), module);
            return result;
        }
    }

    // import.c: import_run_modexport
    private Object loadCApiModuleFromPyModExport(Node node, long modExportFunc, ModuleSpec spec) {
        CompilerAsserts.neverPartOfCompilation();
        NativeContext nativeContext = context.ensureNativeContext();
        PythonThreadState threadState = context.getThreadState(context.getLanguage());
        // return value is of type 'PySlot *'
        long slots = ExternalFunctionInvoker.invokeMODINIT(null, TIMING_INVOKE_MODULE_INIT, nativeContext, BoundaryCallData.getUncached(), threadState,
                        ExternalFunctionSignature.MODINIT.bind(nativeContext, modExportFunc));
        TransformExceptionFromNativeNode.getUncached().execute(node, threadState, spec.name, slots == NULLPTR, true,
                        ErrorMessages.MODULE_EXPORT_HOOK_FAILED, ErrorMessages.MODULE_EXPORT_HOOK_RAISED_EXCEPTION);
        Object module = CExtNodes.createModuleFromSlotsAndSpec(node, context.getCApiContext(), slots, spec);
        if (module instanceof PythonModule pythonModule && pythonModule.getNativeModuleToken() == NULLPTR) {
            // import_run_modexport uses the static top-level slots array as the default token.
            pythonModule.setNativeModuleToken(slots);
        }
        return module;
    }

    @TruffleBoundary
    public PythonModule findExtension(TruffleString filename, TruffleString name) {
        return extensions.get(Pair.create(filename, name));
    }

    public long getClosurePointer(Object executable) {
        CompilerAsserts.neverPartOfCompilation();
        ClosureInfo info = callableClosureByExecutable.get(executable);
        return info == null ? -1 : info.pointer;
    }

    public Object getClosureDelegate(long pointer) {
        CompilerAsserts.neverPartOfCompilation();
        ClosureInfo info = callableClosures.get(pointer);
        return info == null ? null : info.delegate;
    }

    public Object getClosureExecutable(long pointer) {
        CompilerAsserts.neverPartOfCompilation();
        ClosureInfo info = callableClosures.get(pointer);
        return info == null ? null : info.executable;
    }

    public void setClosurePointer(Object delegate, Object executable, long pointer) {
        CompilerAsserts.neverPartOfCompilation();
        var info = new ClosureInfo(delegate, executable, pointer);
        callableClosureByExecutable.put(executable, info);
        callableClosures.put(pointer, info);
        LOGGER.finer(() -> PythonUtils.formatJString("new native closure: (%s, %s) -> %d 0x%x", executable.getClass().getSimpleName(), delegate, pointer, pointer));
    }

    public long registerClosure(String name, NativeSignature signature, MethodHandle methodHandle, Object key, Object delegate) {
        CompilerAsserts.neverPartOfCompilation();
        PythonContext context = getContext();
        long pointer = signature.createClosure(context.ensureNativeContext(), name, methodHandle);
        setClosurePointer(delegate, key, pointer);
        return pointer;
    }

    @TruffleBoundary
    public long getOrAllocateNativePyMethodDef(PyMethodDefHelper pyMethodDef) {
        return methodDefinitions.computeIfAbsent(pyMethodDef, PyMethodDefHelper::allocate);
    }

    /**
     * A table mapping a {@link RootCallTarget} to the appropriate {@link PyCFunctionWrapper}. This
     * could actually be shared between Python contexts but {@link PyCFunctionWrapper} is still a
     * {@link TruffleObject} and so it is assumed to be context-specific although our wrapper
     * doesn't contain any data and is just used for executing code.
     */
    private final ConcurrentHashMap<BuiltinFunctionRootNode, PyCFunctionWrapper> pyCFunctionWrappers = new ConcurrentHashMap<>(4);

    @TruffleBoundary
    public PyCFunctionWrapper getOrCreatePyCFunctionWrapper(BuiltinFunctionRootNode root, Function<BuiltinFunctionRootNode, PyCFunctionWrapper> cons) {
        return pyCFunctionWrappers.computeIfAbsent(root, cons);
    }
}
