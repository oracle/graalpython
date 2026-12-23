/*
 * Copyright (c) 2017, 2026, Oracle and/or its affiliates.
 * Copyright (c) 2015, Regents of the University of California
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
package com.oracle.graal.python;

import static com.oracle.graal.python.annotations.PythonOS.PLATFORM_WIN32;
import static com.oracle.graal.python.nodes.BuiltinNames.T__SIGNAL;
import static com.oracle.graal.python.nodes.StringLiterals.J_PY_EXTENSION;
import static com.oracle.graal.python.nodes.truffle.TruffleStringMigrationHelpers.isJavaString;
import static com.oracle.graal.python.util.PythonUtils.ARRAY_ACCESSOR;
import static com.oracle.graal.python.util.PythonUtils.TS_ENCODING;
import static com.oracle.graal.python.util.PythonUtils.internString;
import static com.oracle.graal.python.util.PythonUtils.tsLiteral;

import java.io.IOException;
import java.io.InputStream;
import java.lang.invoke.VarHandle;
import java.nio.charset.StandardCharsets;
import java.nio.file.InvalidPathException;
import java.util.Arrays;
import java.util.Collections;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.ServiceLoader;
import java.util.WeakHashMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Level;

import org.graalvm.collections.EconomicMap;
import org.graalvm.home.Version;
import org.graalvm.nativeimage.ImageInfo;
import org.graalvm.options.OptionDescriptors;
import org.graalvm.options.OptionKey;
import org.graalvm.options.OptionValues;
import org.graalvm.polyglot.SandboxPolicy;
import org.graalvm.shadowed.com.ibm.icu.text.CaseMap;

import com.oracle.graal.python.annotations.PythonOS;
import com.oracle.graal.python.builtins.Python3Core;
import com.oracle.graal.python.builtins.PythonBuiltinClassType;
import com.oracle.graal.python.builtins.modules.ImpModuleBuiltins;
import com.oracle.graal.python.builtins.modules.SignalModuleBuiltins;
import com.oracle.graal.python.builtins.modules.cext.PythonCextBuiltinRegistry;
import com.oracle.graal.python.builtins.objects.PNone;
import com.oracle.graal.python.builtins.objects.PNotImplemented;
import com.oracle.graal.python.builtins.objects.PythonAbstractObject;
import com.oracle.graal.python.builtins.objects.ellipsis.PEllipsis;
import com.oracle.graal.python.builtins.objects.frame.PFrame;
import com.oracle.graal.python.builtins.objects.function.PArguments;
import com.oracle.graal.python.builtins.objects.module.PythonModule;
import com.oracle.graal.python.builtins.objects.object.PythonObject;
import com.oracle.graal.python.builtins.objects.tuple.StructSequence;
import com.oracle.graal.python.builtins.objects.type.MroShape;
import com.oracle.graal.python.builtins.objects.type.PythonAbstractClass;
import com.oracle.graal.python.builtins.objects.type.PythonManagedClass;
import com.oracle.graal.python.builtins.objects.type.TpSlots;
import com.oracle.graal.python.builtins.objects.type.slots.TpSlot;
import com.oracle.graal.python.builtins.objects.typing.PNoDefault;
import com.oracle.graal.python.compiler.ParserCallbacksImpl;
import com.oracle.graal.python.compiler.bytecode_dsl.BytecodeDSLCompiler;
import com.oracle.graal.python.compiler.bytecode_dsl.BytecodeDSLCompiler.BytecodeDSLCompilerResult;
import com.oracle.graal.python.nodes.PConstructAndRaiseNode;
import com.oracle.graal.python.nodes.bytecode_dsl.BytecodeDSLCodeUnit;
import com.oracle.graal.python.nodes.bytecode_dsl.PBytecodeDSLRootNode;
import com.oracle.graal.python.nodes.call.CallDispatchers;
import com.oracle.graal.python.nodes.call.CallNode;
import com.oracle.graal.python.nodes.exception.TopLevelExceptionHandler;
import com.oracle.graal.python.nodes.frame.GetFrameLocalsNode;
import com.oracle.graal.python.nodes.frame.MaterializeFrameNode;
import com.oracle.graal.python.nodes.function.BuiltinFunctionRootNode;
import com.oracle.graal.python.pegparser.AbstractParser;
import com.oracle.graal.python.pegparser.FutureFeature;
import com.oracle.graal.python.pegparser.InputType;
import com.oracle.graal.python.pegparser.NodeFactory;
import com.oracle.graal.python.pegparser.Parser;
import com.oracle.graal.python.pegparser.sst.ArgTy;
import com.oracle.graal.python.pegparser.sst.ArgumentsTy;
import com.oracle.graal.python.pegparser.sst.ModTy;
import com.oracle.graal.python.pegparser.sst.StmtTy;
import com.oracle.graal.python.pegparser.sst.TypeParamTy;
import com.oracle.graal.python.pegparser.tokenizer.SourceRange;
import com.oracle.graal.python.runtime.CallerFlags;
import com.oracle.graal.python.runtime.GilNode;
import com.oracle.graal.python.runtime.IndirectCallData.BoundaryCallData;
import com.oracle.graal.python.runtime.IndirectCallData.InteropCallData;
import com.oracle.graal.python.runtime.PosixSupport.PosixException;
import com.oracle.graal.python.runtime.PosixSupport.WindowsVersion;
import com.oracle.graal.python.runtime.PythonContext;
import com.oracle.graal.python.runtime.PythonContext.PythonThreadState;
import com.oracle.graal.python.runtime.PythonImageBuildOptions;
import com.oracle.graal.python.runtime.PythonOptions;
import com.oracle.graal.python.runtime.PythonSourceOptions;
import com.oracle.graal.python.runtime.exception.PException;
import com.oracle.graal.python.runtime.object.PFactory;
import com.oracle.graal.python.runtime.platform.GraalPyPlatformInfoProvider;
import com.oracle.graal.python.runtime.platform.GraalPyPlatformInfoProvider.PlatformInfo;
import com.oracle.graal.python.util.Function;
import com.oracle.graal.python.util.PythonUtils;
import com.oracle.graal.python.util.Supplier;
import com.oracle.truffle.api.Assumption;
import com.oracle.truffle.api.CallTarget;
import com.oracle.truffle.api.CompilerAsserts;
import com.oracle.truffle.api.CompilerDirectives;
import com.oracle.truffle.api.CompilerDirectives.CompilationFinal;
import com.oracle.truffle.api.CompilerDirectives.TruffleBoundary;
import com.oracle.truffle.api.ContextThreadLocal;
import com.oracle.truffle.api.RootCallTarget;
import com.oracle.truffle.api.Truffle;
import com.oracle.truffle.api.TruffleFile;
import com.oracle.truffle.api.TruffleLanguage;
import com.oracle.truffle.api.TruffleLogger;
import com.oracle.truffle.api.debug.DebuggerTags;
import com.oracle.truffle.api.dsl.Bind;
import com.oracle.truffle.api.dsl.Idempotent;
import com.oracle.truffle.api.exception.AbstractTruffleException;
import com.oracle.truffle.api.frame.VirtualFrame;
import com.oracle.truffle.api.instrumentation.ProvidedTags;
import com.oracle.truffle.api.instrumentation.StandardTags;
import com.oracle.truffle.api.interop.InteropLibrary;
import com.oracle.truffle.api.interop.TruffleObject;
import com.oracle.truffle.api.interop.UnsupportedMessageException;
import com.oracle.truffle.api.library.CachedLibrary;
import com.oracle.truffle.api.library.ExportLibrary;
import com.oracle.truffle.api.library.ExportMessage;
import com.oracle.truffle.api.nodes.DirectCallNode;
import com.oracle.truffle.api.nodes.EncapsulatingNodeReference;
import com.oracle.truffle.api.nodes.ExecutableNode;
import com.oracle.truffle.api.nodes.Node;
import com.oracle.truffle.api.nodes.RootNode;
import com.oracle.truffle.api.object.Shape;
import com.oracle.truffle.api.source.Source;
import com.oracle.truffle.api.source.Source.SourceBuilder;
import com.oracle.truffle.api.source.SourceSection;
import com.oracle.truffle.api.strings.TruffleString;
import com.oracle.truffle.api.utilities.TruffleWeakReference;

@TruffleLanguage.Registration(id = PythonLanguage.ID, //
                name = PythonLanguage.NAME, //
                sandbox = SandboxPolicy.UNTRUSTED, //
                implementationName = PythonLanguage.IMPLEMENTATION_NAME, //
                version = PythonLanguage.VERSION, //
                dependentLanguages = {"regex"}, //
                characterMimeTypes = {PythonLanguage.MIME_TYPE}, //
                defaultMimeType = PythonLanguage.MIME_TYPE, //
                interactive = true, internal = false, //
                contextPolicy = TruffleLanguage.ContextPolicy.SHARED, //
                fileTypeDetectors = PythonFileDetector.class, //
                website = "https://www.graalvm.org/python/")
@ProvidedTags({
                StandardTags.CallTag.class,
                StandardTags.StatementTag.class,
                StandardTags.RootTag.class,
                StandardTags.RootBodyTag.class,
                StandardTags.TryBlockTag.class,
                StandardTags.ExpressionTag.class,
                StandardTags.ReadVariableTag.class,
                StandardTags.WriteVariableTag.class,
                DebuggerTags.AlwaysHalt.class
})
@Bind.DefaultExpression("get($node)")
public final class PythonLanguage extends TruffleLanguage<PythonContext> {
    public static final String J_GRAALPYTHON_ID = "graalpy";
    public static final TruffleString T_GRAALPYTHON_ID = tsLiteral(J_GRAALPYTHON_ID);
    public static final String ID = "python";
    public static final String NAME = "Python";
    public static final String IMPLEMENTATION_NAME = "GraalPy";
    public static final int MAJOR = 3;
    public static final int MINOR = 13;
    public static final int MICRO = 18;
    public static final int RELEASE_LEVEL_ALPHA = 0xA;
    public static final int RELEASE_LEVEL_BETA = 0xB;
    public static final int RELEASE_LEVEL_CANDIDATE = 0xC;
    public static final int RELEASE_LEVEL_FINAL = 0xF;
    public static final int RELEASE_LEVEL;
    public static final TruffleString RELEASE_LEVEL_STRING;
    public static final String FROZEN_FILENAME_PREFIX = "<frozen ";
    public static final String FROZEN_FILENAME_SUFFIX = ">";

    /**
     * GraalVM version. Unfortunately, we cannot just use {@link Version#getCurrent} as it relies on
     * a GraalVM build, but we may run outside GraalVM. We generate the version during the build
     * that are checked against these constants.
     */
    public static final int GRAALVM_MAJOR;
    public static final int GRAALVM_MINOR;
    public static final int GRAALVM_MICRO;

    /** See {@code mx_graalpython.py:abi_version} */
    public static final String GRAALPY_ABI_VERSION;
    public static final String GRAALPY_ABIFLAGS;
    private static final String BUILD_PLATFORM_GRAALPY_SOABI;
    private static final String BUILD_PLATFORM_GRAALPY_EXT_SUFFIX;
    private static final String BUILD_PLATFORM_GRAALPY_MULTIARCH;

    /* Magic number used to mark pyc files */
    public static final int MAGIC_NUMBER = 21000 + BytecodeDSLCompiler.BYTECODE_VERSION * 10;
    public static final byte[] MAGIC_NUMBER_BYTES = new byte[4];

    static {
        PythonUtils.ARRAY_ACCESSOR_LE.putInt(PythonLanguage.MAGIC_NUMBER_BYTES, 0, PythonLanguage.MAGIC_NUMBER);
        PythonLanguage.MAGIC_NUMBER_BYTES[2] = '\r';
        PythonLanguage.MAGIC_NUMBER_BYTES[3] = '\n';
    }

    /**
     * The version generated at build time is stored in an ASCII-compatible way. Add build time, we
     * added the ordinal value of some base character (in this case {@code '!'}) to ensure that we
     * have a printable character.
     */
    private static final int VERSION_BASE = '!';

    static {
        // The resource file is built by mx from "graalpy-versions" project using mx substitutions.
        try (InputStream is = PythonLanguage.class.getResourceAsStream("/graalpy_versions")) {
            int ch;
            if (MAJOR != (ch = is.read() - VERSION_BASE)) {
                throw new RuntimeException("suite.py version info does not match PythonLanguage#MAJOR: " + ch);
            }
            if (MINOR != (ch = is.read() - VERSION_BASE)) {
                throw new RuntimeException("suite.py version info does not match PythonLanguage#MINOR: " + ch);
            }
            if (MICRO != (ch = is.read() - VERSION_BASE)) {
                throw new RuntimeException("suite.py version info does not match PythonLanguage#MICRO: " + ch);
            }
            GRAALVM_MAJOR = is.read() - VERSION_BASE;
            GRAALVM_MINOR = is.read() - VERSION_BASE;
            GRAALVM_MICRO = is.read() - VERSION_BASE;
            RELEASE_LEVEL = is.read() - VERSION_BASE;
            switch (RELEASE_LEVEL) {
                case RELEASE_LEVEL_ALPHA:
                    RELEASE_LEVEL_STRING = tsLiteral("alpha");
                    break;
                case RELEASE_LEVEL_BETA:
                    RELEASE_LEVEL_STRING = tsLiteral("beta");
                    break;
                case RELEASE_LEVEL_CANDIDATE:
                    RELEASE_LEVEL_STRING = tsLiteral("candidate");
                    break;
                case RELEASE_LEVEL_FINAL:
                default:
                    RELEASE_LEVEL_STRING = tsLiteral("final");
            }
            String[] abiParts = new String(is.readAllBytes(), StandardCharsets.US_ASCII).split("\\R", 5);
            GRAALPY_ABI_VERSION = abiParts[0].strip();
            GRAALPY_ABIFLAGS = abiParts.length > 1 ? abiParts[1].strip() : "";
            BUILD_PLATFORM_GRAALPY_SOABI = abiParts.length > 2 ? abiParts[2].strip() : "";
            BUILD_PLATFORM_GRAALPY_EXT_SUFFIX = abiParts.length > 3 ? abiParts[3].strip() : "";
            BUILD_PLATFORM_GRAALPY_MULTIARCH = abiParts.length > 4 ? abiParts[4].strip() : "";
        } catch (IOException e) {
            throw new RuntimeException(e);
        }
        if (ImageInfo.inImageBuildtimeCode()) {
            PLATFORM_INFO = getPlatformInfo();
        }
    }

    private static PlatformInfo PLATFORM_INFO;

    @TruffleBoundary
    public static PlatformInfo getPlatformInfo() {
        if (PLATFORM_INFO == null) {
            if (ImageInfo.inImageRuntimeCode()) {
                throw new IllegalStateException("GraalPy platform metadata must be initialized while building a native image");
            }
            ModuleLayer layer = PythonLanguage.class.getModule().getLayer();
            ServiceLoader<GraalPyPlatformInfoProvider> providers = layer != null
                            ? ServiceLoader.load(layer, GraalPyPlatformInfoProvider.class)
                            : ServiceLoader.load(GraalPyPlatformInfoProvider.class, PythonLanguage.class.getClassLoader());
            PLATFORM_INFO = providers.findFirst().map(GraalPyPlatformInfoProvider::getPlatformInfo).orElseGet(
                            () -> new PlatformInfo(BUILD_PLATFORM_GRAALPY_SOABI, BUILD_PLATFORM_GRAALPY_EXT_SUFFIX, BUILD_PLATFORM_GRAALPY_MULTIARCH));
        }
        return PLATFORM_INFO;
    }

    public static final int RELEASE_SERIAL = 0;
    public static final int VERSION_HEX = MAJOR << 24 |
                    MINOR << 16 |
                    MICRO << 8 |
                    RELEASE_LEVEL << 4 |
                    RELEASE_SERIAL;
    public static final String VERSION = MAJOR + "." + MINOR + "." + MICRO;
    // Rarely updated version of the C API, we should take it from the imported CPython version
    public static final int API_VERSION = 1013;

    public static final String MIME_TYPE = "text/x-python";

    public static final String[] T_DEFAULT_PYTHON_EXTENSIONS = new String[]{J_PY_EXTENSION, ".pyc"};

    public static final TruffleLogger LOGGER = TruffleLogger.getLogger(ID, PythonLanguage.class);

    private static final LanguageReference<PythonLanguage> REFERENCE = LanguageReference.create(PythonLanguage.class);

    // Should be removed when GR-59720 - allow null location for safepoint is implemented
    @CompilationFinal public RootNode unavailableSafepointLocation;

    private static final class DummyRootNode extends RootNode {
        protected DummyRootNode(TruffleLanguage<?> language) {
            super(language);
        }

        @Override
        public Object execute(VirtualFrame frame) {
            return null;
        }
    }

    /**
     * This assumption will be valid if no context set a trace or profile function at any point.
     * Calling sys.settrace(None) or sys.setprofile(None) will not invalidate it
     */
    public final Assumption noTracingOrProfilingAssumption = Assumption.create("No tracing function was set");

    @CompilationFinal private boolean singleContext = true;

    @Idempotent
    public boolean isSingleContext() {
        return singleContext;
    }

    /**
     * This assumption will be valid if all contexts are single-threaded. Hence, it will be
     * invalidated as soon as at least one context has been initialized for multi-threading.
     */
    public final Assumption singleThreadedAssumption = Truffle.getRuntime().createAssumption("Only a single thread is active");

    /**
     * This assumption is valid as long as there is no registered class for custom interop behavior.
     */
    public final Assumption noInteropTypeRegisteredAssumption = Truffle.getRuntime().createAssumption("No class for interop registered");

    /**
     * Root nodes that are populated during native-image build time and then only read at image
     * runtime. Using {@link EconomicMap} avoids embedding a large number of
     * {@link java.util.concurrent.ConcurrentHashMap.Node} objects into the image heap.
     */
    private final EconomicMap<Object, RootNode> imageBuildtimeCachedRootNodes = ImageInfo.inImageCode() ? EconomicMap.create() : null;
    /**
     * Root nodes added after image startup, or all cached root nodes when running on the JVM.
     */
    private final ConcurrentHashMap<Object, RootNode> runtimeCachedRootNodes = new ConcurrentHashMap<>();

    @CompilationFinal(dimensions = 1) private RootCallTarget[] capiCallTargets;
    @CompilationFinal(dimensions = 1) private final BuiltinFunctionRootNode[] builtinSlotsRootNodes;

    /**
     * We cannot initialize call targets in language ctor and the next suitable hook is context
     * initialization, but that is called multiple times. We use this flag to run the language
     * specific initialization only once.
     */
    private volatile boolean isLanguageInitialized;

    private final Shape emptyShape = Shape.newBuilder().allowImplicitCastIntToDouble(false).allowImplicitCastIntToLong(true).shapeFlags(0).propertyAssumptions(true).build();
    @CompilationFinal(dimensions = 1) private final Shape[] builtinTypeInstanceShapes = new Shape[PythonBuiltinClassType.VALUES.length];

    @CompilationFinal(dimensions = 1) public static final Object[] CONTEXT_INSENSITIVE_SINGLETONS = new Object[]{PNone.NONE, PEllipsis.INSTANCE,
                    PNotImplemented.NOT_IMPLEMENTED, PNoDefault.NO_DEFAULT, Boolean.TRUE, Boolean.FALSE};

    @CompilationFinal(dimensions = 1) private volatile Object[] engineOptionsStorage;
    @CompilationFinal private volatile OptionValues engineOptions;
    @CompilationFinal private boolean useNativePrimitiveStorage;

    /** For fast access to the PythonThreadState object by the owning thread. */
    private final ContextThreadLocal<PythonThreadState> threadState = locals.createContextThreadLocal(PythonContext.PythonThreadState::new);

    /** Whether to release the GIL around interop calls. */
    private final ContextThreadLocal<boolean[]> shouldGilBeLockedDuringForeignCalls = locals.createContextThreadLocal((c, t) -> new boolean[]{false});

    private final MroShape mroShapeRoot = MroShape.createRoot();

    /**
     * A generic source cache for all kinds of {@link Source} objects. For example, this should be
     * used to cache synthetic sources to ensure code sharing.
     */
    private final ConcurrentHashMap<Object, Source> sourceCache = new ConcurrentHashMap<>();

    /*
     * A map from sources without content to either a Source object with content or a TruffleFile
     * that can be used to construct such object.
     */
    private final WeakHashMap<Source, Object> originalSources = new WeakHashMap<>();

    @Idempotent
    public static PythonLanguage get(Node node) {
        return REFERENCE.get(node);
    }

    public PythonLanguage() {
        // Make sure all the builtin slot classes are initialized
        if (PythonBuiltinClassType.PythonClass.getSlots() == null) {
            throw new IllegalStateException("Slots must be initialized in PythonBuiltinClassType static initializer");
        }
        builtinSlotsRootNodes = new BuiltinFunctionRootNode[TpSlot.getBuiltinsCallTargetsCount()];
    }

    /**
     * <b>DO NOT DIRECTLY USE THIS METHOD !!!</b> Instead, use
     * {@link PythonContext#getThreadState(PythonLanguage)}}.
     */
    public ContextThreadLocal<PythonThreadState> getThreadStateLocal() {
        return threadState;
    }

    /**
     * <b>DO NOT DIRECTLY USE THIS METHOD !!!</b>
     */
    public ContextThreadLocal<boolean[]> shouldGilBeLockedDuringForeignCalls() {
        return shouldGilBeLockedDuringForeignCalls;
    }

    public MroShape getMroShapeRoot() {
        return mroShapeRoot;
    }

    @Override
    protected void finalizeContext(PythonContext context) {
        context.finalizeContext();
        super.finalizeContext(context);
        // trigger cleanup of stale entries in weak hash maps
        interopCallDataMap.size();
        boundaryCallDataMap.size();
    }

    @Override
    protected void disposeContext(PythonContext context) {
        if (context.getCApiContext() != null) {
            context.getCApiContext().dispose();
        }
        super.disposeContext(context);
    }

    @Override
    protected boolean areOptionsCompatible(OptionValues firstOptions, OptionValues newOptions) {
        return PythonOptions.areOptionsCompatible(firstOptions, newOptions);
    }

    @Override
    protected boolean patchContext(PythonContext context, Env newEnv) {
        if (!areOptionsCompatible(context.getEnv().getOptions(), newEnv.getOptions())) {
            Python3Core.writeInfo("Cannot use preinitialized context.");
            return false;
        }
        context.resetPerfCounter();
        context.initializeHomeAndPrefixPaths(newEnv, getLanguageHome());
        Python3Core.writeInfo("Using preinitialized context.");
        context.patch(newEnv);
        return true;
    }

    @Override
    protected PythonContext createContext(Env env) {
        getPlatformInfo();
        final PythonContext context = new PythonContext(this, env);

        Object[] engineOptionsUnroll = this.engineOptionsStorage;
        if (engineOptionsUnroll == null) {
            this.engineOptionsStorage = PythonOptions.createEngineOptionValuesStorage(env);
        } else {
            assert Arrays.equals(engineOptionsUnroll, PythonOptions.createEngineOptionValuesStorage(env)) : "invalid engine options";
        }

        OptionValues options = this.engineOptions;
        if (options == null) {
            this.engineOptions = PythonOptions.createEngineOptions(env);
        } else {
            assert areOptionsCompatible(options, PythonOptions.createEngineOptions(env)) : "invalid engine options";
        }
        this.useNativePrimitiveStorage = getEngineOption(PythonOptions.UseNativePrimitiveStorageStrategy);

        return context;
    }

    @Idempotent
    public <T> T getEngineOption(OptionKey<T> key) {
        assert engineOptions != null;
        if (CompilerDirectives.inInterpreter()) {
            return engineOptions.get(key);
        } else {
            return PythonOptions.getOptionUnrolling(this.engineOptionsStorage, PythonOptions.getEngineOptionKeys(), key);
        }
    }

    @Idempotent
    public int getOptimizationLevel() {
        // Preserve the existing boolean option as an alias for level 1.
        return Math.max(getEngineOption(PythonOptions.OptimizationLevel), getEngineOption(PythonOptions.PythonOptimizeFlag) ? 1 : 0);
    }

    public boolean useNativePrimitiveStorage() {
        return useNativePrimitiveStorage;
    }

    @Override
    protected OptionDescriptors getOptionDescriptors() {
        return PythonOptions.DESCRIPTORS;
    }

    @Override
    protected OptionDescriptors getSourceOptionDescriptors() {
        return PythonSourceOptions.DESCRIPTORS;
    }

    @Override
    protected void initializeContext(PythonContext context) {
        if (!isLanguageInitialized) {
            initializeLanguage();
        }
        if (PythonOS.isUnsupported() && context.getEnv().isNativeAccessAllowed()) {
            LOGGER.log(Level.WARNING, "Loading native libraries into GraalPy on unsupported platforms. " +
                            "You can ensure that native access is disallowed for this context and configure GraalPy to use Java backends where possible. " +
                            "Refer to https://www.graalvm.org/python/docs/ for more information on native and Java module backends. " +
                            "This is not fatal, because other languages may allow native libraries to run on this platform in the same context, " +
                            "but attempting to load a native library on GraalPy will fail.");
        }
        context.initializeHomeAndPrefixPaths(context.getEnv(), getLanguageHome());
        context.initialize();
    }

    private synchronized void initializeLanguage() {
        if (!isLanguageInitialized) {
            TpSlots.initializeBuiltinSlots(this);
            unavailableSafepointLocation = new DummyRootNode(this);
            isLanguageInitialized = true;
        }
    }

    public static SourceBuilder setPythonOptions(SourceBuilder sourceBuilder, InputType kind, int optimize, int flags) {
        String sourceKind = switch (kind) {
            case FILE -> "file";
            case EVAL -> "eval";
            case SINGLE -> "single";
            default -> throw CompilerDirectives.shouldNotReachHere("unsupported source kind: " + kind);
        };
        return sourceBuilder.mimeType(PythonLanguage.MIME_TYPE) //
                        .option("python.Optimize", Integer.toString(optimize)) //
                        .option("python.Flags", Integer.toString(flags & FutureFeature.ALL_FLAGS)) //
                        .option("python.Kind", sourceKind);
    }

    @Override
    protected CallTarget parse(ParsingRequest request) {
        PythonContext context = PythonContext.get(null);
        Source source = request.getSource();
        if (!request.getArgumentNames().isEmpty() && source.isInteractive()) {
            throw new IllegalStateException("parse with arguments not allowed for interactive sources");
        }
        InputType inputType;
        OptionValues sourceOptions = request.getOptionValues();
        int optimize = sourceOptions.get(PythonSourceOptions.Optimize);
        EnumSet<FutureFeature> futureFeatures;
        boolean topLevel;
        List<String> argumentNames;
        EnumSet<AbstractParser.Flags> parserFlags = EnumSet.noneOf(AbstractParser.Flags.class);
        if (source.isInteractive()) {
            inputType = InputType.SINGLE;
            futureFeatures = EnumSet.noneOf(FutureFeature.class);
            topLevel = true;
            argumentNames = request.getArgumentNames();
            parserFlags.add(AbstractParser.Flags.INTERACTIVE_TERMINAL);
        } else {
            String kind = sourceOptions.get(PythonSourceOptions.Kind);
            topLevel = kind.isEmpty();
            inputType = switch (kind) {
                case "", "file" -> InputType.FILE;
                case "eval" -> InputType.EVAL;
                case "single" -> InputType.SINGLE;
                default -> throw CompilerDirectives.shouldNotReachHere("unknown compilation kind: " + kind);
            };
            int flags = sourceOptions.get(PythonSourceOptions.Flags);
            futureFeatures = FutureFeature.fromFlags(flags);
            argumentNames = request.getArgumentNames().isEmpty() ? null : request.getArgumentNames();
        }
        return parse(context, source, inputType, topLevel, optimize, parserFlags, argumentNames, futureFeatures);
    }

    public RootCallTarget callTargetFromBytecode(Source source, BytecodeDSLCodeUnit code) {
        return callTargetFromBytecode(source, code, source.isInternal());
    }

    public RootCallTarget callTargetFromBytecode(Source source, BytecodeDSLCodeUnit code, boolean isInternal) {
        RootNode rootNode = code.createRootNode(this, isInternal);
        return PythonUtils.getOrCreateCallTarget(rootNode);
    }

    public RootCallTarget parse(PythonContext context, Source source, InputType type, boolean topLevel, int optimize, List<String> argumentNames,
                    EnumSet<FutureFeature> futureFeatures) {
        return parse(context, source, type, topLevel, optimize, EnumSet.noneOf(AbstractParser.Flags.class), argumentNames, futureFeatures);
    }

    public RootCallTarget parse(PythonContext context, Source source, InputType type, boolean topLevel, int optimize, EnumSet<AbstractParser.Flags> parserFlags,
                    List<String> argumentNames, EnumSet<FutureFeature> futureFeatures) {
        ParserCallbacksImpl errorCb = new ParserCallbacksImpl(source, PythonOptions.isPExceptionWithJavaStacktrace(this));
        try {
            if (context.getEnv().getOptions().get(PythonOptions.ParserLogFiles)) {
                LOGGER.log(Level.FINE, () -> "parse '" + source.getName() + "'");
            }
            Parser parser = BytecodeDSLCompiler.createParser(source.getCharacters().toString(), errorCb, type, parserFlags, PythonLanguage.MINOR);
            ModTy mod = (ModTy) parser.parse();
            assert mod != null;
            return compileModule(context, mod, source, topLevel, optimize, argumentNames, errorCb, futureFeatures);
        } catch (PException e) {
            if (topLevel) {
                PythonUtils.getOrCreateCallTarget(new TopLevelExceptionHandler(this, e, source)).call();
            }
            throw e;
        }
    }

    @TruffleBoundary
    public RootCallTarget compileModule(PythonContext context, ModTy modIn, Source source, boolean topLevel, int optimize, List<String> argumentNames,
                    ParserCallbacksImpl errorCallback, int flags) {
        return compileModule(context, modIn, source, topLevel, optimize, argumentNames, errorCallback, FutureFeature.fromFlags(flags));
    }

    @TruffleBoundary
    public RootCallTarget compileModule(PythonContext context, ModTy modIn, Source source, boolean topLevel, int optimize, List<String> argumentNames,
                    ParserCallbacksImpl errorCallback, EnumSet<FutureFeature> futureFeatures) {
        ParserCallbacksImpl errorCb = errorCallback;
        if (errorCb == null) {
            errorCb = new ParserCallbacksImpl(source, PythonOptions.isPExceptionWithJavaStacktrace(this));
        }
        try {
            boolean hasArguments = argumentNames != null && !argumentNames.isEmpty();
            final ModTy mod;
            if (hasArguments) {
                mod = transformASTForExecutionWithArguments(argumentNames, modIn);
            } else {
                mod = modIn;
            }

            int resolvedOptimize = optimize >= 0 ? optimize : getOptimizationLevel();
            RootNode rootNode = compileForBytecodeDSLInterpreter(mod, source, resolvedOptimize, errorCb, futureFeatures);

            if (topLevel) {
                GilNode gil = GilNode.getUncached();
                boolean wasAcquired = gil.acquire(context, rootNode);
                try {
                    errorCb.triggerDeprecationWarnings();
                } finally {
                    gil.release(context, wasAcquired);
                }
            }
            if (hasArguments) {
                rootNode = new RootNodeWithArguments(this, rootNode);
            }
            if (topLevel) {
                rootNode = new TopLevelExceptionHandler(this, rootNode, source);
            }
            return PythonUtils.getOrCreateCallTarget(rootNode);
        } catch (PException e) {
            if (topLevel) {
                PythonUtils.getOrCreateCallTarget(new TopLevelExceptionHandler(this, e, source)).call();
            }
            throw e;
        }
    }

    private RootNode compileForBytecodeDSLInterpreter(ModTy mod, Source source, int optimize,
                    ParserCallbacksImpl parserCallbacks, EnumSet<FutureFeature> futureFeatures) {
        BytecodeDSLCompilerResult result = BytecodeDSLCompiler.compile(this, mod, source, optimize, parserCallbacks, futureFeatures);
        return result.rootNode();
    }

    private static ModTy transformASTForExecutionWithArguments(List<String> argumentNames, ModTy mod) {
        NodeFactory nodeFactory = new NodeFactory();
        ArgTy[] astArgArray = new ArgTy[argumentNames.size()];
        for (int i = 0; i < astArgArray.length; i++) {
            astArgArray[i] = nodeFactory.createArgument(argumentNames.get(i), null, null, SourceRange.ARTIFICIAL_RANGE);
        }
        ArgumentsTy astArgs = nodeFactory.createArguments(null, null, astArgArray, null, null);
        StmtTy[] body = ((ModTy.Module) mod).body;
        if (body != null && body.length > 0) {
            body = Arrays.copyOf(body, body.length);
            StmtTy lastStmt = body[body.length - 1];
            if (lastStmt instanceof StmtTy.Expr) {
                body[body.length - 1] = nodeFactory.createReturn(((StmtTy.Expr) lastStmt).value, lastStmt.getSourceRange());
            }
        }
        String fnName = "execute";
        StmtTy astFunction = nodeFactory.createFunctionDef(fnName, astArgs, body, null, null, new TypeParamTy[0], SourceRange.ARTIFICIAL_RANGE);
        /*
         * We cannot use a return in a module, but we piggy-back on the fact that we return the last
         * expression in a module (see Compiler)
         */
        StmtTy astGetFunction = nodeFactory.createExpression(nodeFactory.createVariable(fnName, SourceRange.ARTIFICIAL_RANGE), SourceRange.ARTIFICIAL_RANGE);
        return nodeFactory.createModule(new StmtTy[]{astFunction, astGetFunction}, ((ModTy.Module) mod).typeIgnores, SourceRange.ARTIFICIAL_RANGE);
    }

    private static class RootNodeWithArguments extends RootNode {
        private final RootNode innerRootNode;
        @Child private DirectCallNode callModuleNode;
        @Child private CallNode callFunctionNode;

        public RootNodeWithArguments(PythonLanguage language, RootNode innerRootNode) {
            super(language);
            this.innerRootNode = innerRootNode;
            callModuleNode = DirectCallNode.create(innerRootNode.getCallTarget());
            callFunctionNode = CallNode.create();
        }

        @Override
        public Object execute(VirtualFrame frame) {
            Object function = callModuleNode.call(frame.getArguments());
            Object[] arguments = PythonUtils.arrayCopyOfRange(frame.getArguments(), PArguments.USER_ARGUMENTS_OFFSET, frame.getArguments().length);
            return callFunctionNode.execute(frame, function, arguments);
        }

        @Override
        public SourceSection getSourceSection() {
            return innerRootNode.getSourceSection();
        }

        @Override
        public String getName() {
            return innerRootNode.getName();
        }
    }

    public static RootNode unwrapRootNode(RootNode rootNode) {
        if (rootNode instanceof RootNodeWithArguments rootNodeWithArguments) {
            return rootNodeWithArguments.innerRootNode;
        }
        return rootNode;
    }

    @Override
    public ExecutableNode parse(InlineParsingRequest request) {
        PythonContext context = PythonContext.get(null);
        RootCallTarget callTarget = parse(context, request.getSource(), InputType.EVAL, false, request.getOptionValues().get(PythonSourceOptions.Optimize), null,
                        EnumSet.noneOf(FutureFeature.class));
        return new ExecutableNode(this) {
            @Child private GilNode gilNode = GilNode.create();
            @Child private CallDispatchers.SimpleGenericIndirectInvokeNode invokeNode = CallDispatchers.SimpleGenericIndirectInvokeNode.create();
            @Child private MaterializeFrameNode materializeFrameNode = MaterializeFrameNode.create();
            @Child private GetFrameLocalsNode getFrameLocalsNode = GetFrameLocalsNode.create();

            @Override
            public Object execute(VirtualFrame frame) {
                Object[] arguments = PArguments.create();
                PFrame pFrame = materializeFrameNode.execute(this, false, CallerFlags.NEEDS_LOCALS, frame);
                Object pLocals = getFrameLocalsNode.executeCached(frame, pFrame, true);
                PArguments.setSpecialArgument(arguments, pLocals);
                PArguments.setCodeObject(arguments, PFactory.createCode(getLanguage(PythonLanguage.class), callTarget));
                PArguments.setGlobals(arguments, PArguments.getGlobals(frame));
                boolean wasAcquired = gilNode.acquire();
                try {
                    return invokeNode.execute(frame, callTarget, arguments);
                } finally {
                    gilNode.release(wasAcquired);
                }
            }
        };
    }

    @Override
    protected Object getLanguageView(PythonContext context, Object value) {
        assert !(value instanceof PythonAbstractObject);
        InteropLibrary interopLib = InteropLibrary.getFactory().getUncached(value);
        PythonLanguage language = context.getLanguage();
        try {
            if (interopLib.isBoolean(value)) {
                return new ForeignLanguageView(interopLib.asBoolean(value));
            } else if (interopLib.isString(value)) {
                return PFactory.createString(language, interopLib.asTruffleString(value).switchEncodingUncached(TS_ENCODING));
            } else if (value instanceof Byte || value instanceof Short || value instanceof Integer || value instanceof Long) {
                // TODO: (tfel) once the interop protocol allows us to
                // distinguish fixed point from floating point reliably, we can
                // remove this branch
                return PFactory.createInt(language, interopLib.asLong(value));
            } else if (value instanceof Float || value instanceof Double) {
                // TODO: (tfel) once the interop protocol allows us to
                // distinguish fixed point from floating point reliably, we can
                // remove this branch
                return PFactory.createFloat(language, interopLib.asDouble(value));
            } else if (interopLib.fitsInLong(value)) {
                return PFactory.createInt(language, interopLib.asLong(value));
            } else if (interopLib.fitsInDouble(value)) {
                return PFactory.createFloat(language, interopLib.asDouble(value));
            } else {
                return new ForeignLanguageView(value);
            }
        } catch (UnsupportedMessageException e) {
            CompilerDirectives.transferToInterpreterAndInvalidate();
            throw new IllegalStateException(e);
        }
    }

    @ExportLibrary(value = InteropLibrary.class, delegateTo = "delegate")
    public static final class ForeignLanguageView implements TruffleObject {
        public final Object delegate;

        ForeignLanguageView(Object delegate) {
            this.delegate = delegate;
        }

        @ExportMessage
        @TruffleBoundary
        String toDisplayString(boolean allowSideEffects,
                        @CachedLibrary("this.delegate") InteropLibrary lib) {
            if (delegate instanceof Boolean b) {
                return b ? "True" : "False";
            }
            return "<foreign '" + lib.toDisplayString(delegate, allowSideEffects) + "'>";
        }

        @ExportMessage
        boolean hasMetaObject(@CachedLibrary("this.delegate") InteropLibrary lib) {
            return delegate instanceof Boolean || lib.hasMetaObject(delegate);
        }

        @ExportMessage
        Object getMetaObject(@CachedLibrary("this.delegate") InteropLibrary lib) throws UnsupportedMessageException {
            return delegate instanceof Boolean ? PythonBuiltinClassType.Boolean : lib.getMetaObject(delegate);
        }

        @ExportMessage
        @SuppressWarnings("static-method")
        boolean hasLanguageId() {
            return true;
        }

        @ExportMessage
        @SuppressWarnings("static-method")
        String getLanguageId() {
            return PythonLanguage.ID;
        }
    }

    public String getHome() {
        return getLanguageHome();
    }

    /**
     * If this object can be cached in the AST.
     */
    @Idempotent
    public static boolean canCache(Object value) {
        CompilerAsserts.neverPartOfCompilation();
        // We cache strings with at most 16 characters. This corresponds to byte length of 64 for
        // TruffleStrings since we are using UTF-32 encoding. Note that if the string contains only
        // ASCII characters, which is the usual case, the actual amount of memory taken by the
        // string is just 16 bytes - TruffleString#byteLength() reports the length as if the string
        // was not compacted.
        return value instanceof Long ||
                        value instanceof Integer ||
                        value instanceof Boolean ||
                        value instanceof Double ||
                        (isJavaString(value) && ((String) value).length() <= 16) ||
                        (value instanceof TruffleString && ((TruffleString) value).byteLength(TS_ENCODING) <= 64) ||
                        isContextInsensitiveSingleton(value);
    }

    private static boolean isContextInsensitiveSingleton(Object value) {
        for (Object singleton : CONTEXT_INSENSITIVE_SINGLETONS) {
            if (value == singleton) {
                return true;
            }
        }
        return false;
    }

    @Override
    protected boolean isVisible(PythonContext context, Object value) {
        return value != PNone.NONE && value != PNone.NO_VALUE;
    }

    @Override
    protected Object getScope(PythonContext context) {
        return context.getTopScopeObject();
    }

    @TruffleBoundary
    public static TruffleLogger getLogger(Class<?> clazz) {
        return TruffleLogger.getLogger(ID, clazz);
    }

    @TruffleBoundary
    public static TruffleLogger getLogger(String name) {
        return TruffleLogger.getLogger(ID, name);
    }

    /**
     * Loggers that should report any known incompatibility with CPython, which is silently ignored
     * in order to be able to continue the execution. Example is setting the stack size limit: it
     * would be too drastic measure to raise error, because the program may continue and work
     * correctly even if it is ignored.
     *
     * The logger name is prefixed with "compatibility" such that
     * {@code --log.python.compatibility.level=LEVEL} can turn on compatibility related logging for
     * all classes.
     */
    @TruffleBoundary
    public static TruffleLogger getCompatibilityLogger(Class<?> clazz) {
        return TruffleLogger.getLogger(ID, "compatibility." + clazz.getName());
    }

    public static Source newSource(PythonContext ctxt, TruffleString tsrc, TruffleString name, boolean mayBeFile, InputType inputType, int optimize, int flags) {
        return newSource(ctxt, tsrc, name, mayBeFile, inputType, optimize, flags, true);
    }

    public static Source newSource(PythonContext ctxt, TruffleString tsrc, TruffleString name, boolean mayBeFile, InputType inputType, int optimize, int flags, boolean cached) {
        try {
            SourceBuilder sourceBuilder = null;
            String src = tsrc.toJavaStringUncached();
            if (mayBeFile) {
                try {
                    TruffleFile truffleFile = ctxt.getPublicTruffleFileRelaxed(name.toJavaStringUncached(), PythonLanguage.T_DEFAULT_PYTHON_EXTENSIONS);
                    if (truffleFile.exists()) {
                        // XXX: (tfel): We don't know if the expression has anything to do with the
                        // filename that's given. We would really have to compare the entire
                        // contents, but as a first approximation, we compare the content lengths.
                        // We override the contents of the source builder with the given source
                        // regardless.
                        if (src.length() == truffleFile.size() || src.getBytes().length == truffleFile.size()) {
                            sourceBuilder = Source.newBuilder(ID, truffleFile);
                            sourceBuilder.content(src);
                            // The path of the source is canonical; SyntaxError.filename uses the
                            // given name, like co_filename.
                            sourceBuilder.option("python.Filename", name.toJavaStringUncached());
                        }
                    }
                } catch (SecurityException | IOException | InvalidPathException e) {
                    sourceBuilder = null;
                }
            }
            if (sourceBuilder == null) {
                sourceBuilder = Source.newBuilder(ID, src, name.toJavaStringUncached());
            }
            sourceBuilder = PythonLanguage.setPythonOptions(sourceBuilder, inputType, optimize, flags);
            sourceBuilder.cached(cached);
            return newSource(ctxt, sourceBuilder);
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    public static Source newSource(PythonContext ctxt, TruffleFile src, String name) throws IOException {
        return newSource(ctxt, src, name, true);
    }

    public static Source newSource(PythonContext ctxt, TruffleFile src, String name, boolean cached) throws IOException {
        return newSource(ctxt, Source.newBuilder(ID, src).name(name).cached(cached));
    }

    private static Source newSource(PythonContext context, SourceBuilder srcBuilder) throws IOException {
        if (getPythonOS() == PLATFORM_WIN32 && context.getEnv().isPreInitialization()) {
            // canonicalization on windows means something else than on linux and causes issues
            // with paths
            srcBuilder.canonicalizePath(false);
        }
        if (shouldMarkSourceInternal(context)) {
            srcBuilder.internal(true);
        }
        return srcBuilder.build();
    }

    public static boolean shouldMarkSourceInternal(PythonContext ctxt) {
        return !ctxt.isCoreInitialized() && !ctxt.getLanguage().getEngineOption(PythonOptions.ExposeInternalSources);
    }

    @Override
    protected void initializeMultipleContexts() {
        super.initializeMultipleContexts();
        singleContext = false;
    }

    private record BytecodeTargetCacheEntry(long sourceHash, CallTarget callTarget) {
    }

    private final ConcurrentHashMap<TruffleString, BytecodeTargetCacheEntry> cachedBytecodeTargets = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<BytecodeDSLCodeUnit, CallTarget> cachedFrozenTargets = new ConcurrentHashMap<>();

    private record SourceTargetCacheKey(TruffleString filename, InputType inputType, int optimize, int flags) {
    }

    private record SourceTargetCacheEntry(Source source, CallTarget callTarget) {
    }

    private final ConcurrentHashMap<SourceTargetCacheKey, SourceTargetCacheEntry> cachedSourceTargets = new ConcurrentHashMap<>();

    @TruffleBoundary
    public CallTarget cacheBytecodeTarget(TruffleString filename, long sourceHash, Supplier<CallTarget> createTarget) {
        if (singleContext) {
            return createTarget.get();
        }
        TruffleString key = internString(filename);
        CallTarget callTarget = cachedBytecodeTargets.compute(key, (k, oldEntry) -> {
            if (oldEntry != null && oldEntry.sourceHash() == sourceHash) {
                return oldEntry;
            }
            LOGGER.log(Level.FINEST, () -> "Caching CallTarget for bytecode file " + filename);
            return new BytecodeTargetCacheEntry(sourceHash, createTarget.get());
        }).callTarget();
        /*
         * A source import may have populated the source cache before it created its bytecode file.
         * Once we have successfully loaded that bytecode file, keep only the bytecode file cached.
         */
        cachedSourceTargets.keySet().removeIf(sourceKey -> sourceKey.filename() == key);
        return callTarget;
    }

    @TruffleBoundary
    public CallTarget cacheSourceTarget(TruffleString filename, TruffleString sourceText, InputType inputType, int optimize, int flags, Supplier<CallTarget> createTarget) {
        if (singleContext) {
            return createTarget.get();
        }
        SourceTargetCacheKey key = new SourceTargetCacheKey(internString(filename), inputType, optimize, flags);
        return cachedSourceTargets.compute(key, (k, oldEntry) -> {
            if (oldEntry != null && sourceText.toJavaStringUncached().contentEquals(oldEntry.source().getCharacters())) {
                return oldEntry;
            }
            LOGGER.log(Level.FINEST, () -> "Caching CallTarget for source file " + filename);
            RootCallTarget callTarget = (RootCallTarget) createTarget.get();
            PBytecodeDSLRootNode rootNode = (PBytecodeDSLRootNode) callTarget.getRootNode();
            Source source = rootNode.getSource();
            return new SourceTargetCacheEntry(source, callTarget);
        }).callTarget();
    }

    @TruffleBoundary
    public CallTarget cacheFrozenTarget(BytecodeDSLCodeUnit code, Supplier<CallTarget> createTarget) {
        if (singleContext) {
            return createTarget.get();
        }
        return cachedFrozenTargets.computeIfAbsent(code, k -> {
            LOGGER.log(Level.FINEST, () -> "Caching CallTarget for frozen code " + code.qualname);
            return createTarget.get();
        });
    }

    public long cacheKeyForBytecode(byte[] code, int length) {
        if (singleContext) {
            // No caching in single context
            return 0;
        }
        byte[] hashBytes = ImpModuleBuiltins.SourceHashNode.hashSource(0, code, length);
        return ARRAY_ACCESSOR.getLong(hashBytes, 0);
    }

    private static final Source LINEBREAK_REGEX_SOURCE = Source.newBuilder("regex", "/\r\n|[\n\u000B\u000C\r\u0085\u2028\u2029]/", "re_linebreak") //
                    .option("regex.Flavor", "Python") //
                    .option("regex.Encoding", "UTF-32") //
                    .mimeType("application/tregex") //
                    .internal(true) //
                    .build();
    @CompilationFinal private Object cachedTRegexLineBreakRegex;

    public Object getCachedTRegexLineBreakRegex(Node location, PythonContext context) {
        CompilerAsserts.partialEvaluationConstant(this);
        if (cachedTRegexLineBreakRegex == null) {
            CompilerDirectives.transferToInterpreterAndInvalidate();
            cachedTRegexLineBreakRegex = context.getEnv().parseInternal(LINEBREAK_REGEX_SOURCE).call(location);
        }
        return cachedTRegexLineBreakRegex;
    }

    @CompilationFinal private CaseMap.Title cachedICUTitleCaser;

    public CaseMap.Title getCachedICUTitleCaser() {
        CompilerAsserts.partialEvaluationConstant(this);
        if (cachedICUTitleCaser == null) {
            CompilerDirectives.transferToInterpreterAndInvalidate();
            cachedICUTitleCaser = CaseMap.toTitle().wholeString().noBreakAdjustment();
        }
        return cachedICUTitleCaser;
    }

    @CompilationFinal private WindowsVersion windowsVersion;

    public WindowsVersion getWindowsVersion(Node node) {
        if (windowsVersion == null) {
            CompilerDirectives.transferToInterpreterAndInvalidate();
            assert !ImageInfo.inImageBuildtimeCode();
            try {
                windowsVersion = PythonContext.get(node).getPosixSupport().getWindowsVersion();
            } catch (PosixException e) {
                EncapsulatingNodeReference encapsulating = EncapsulatingNodeReference.getCurrent();
                Node previousNode = encapsulating.set(node);
                try {
                    throw PConstructAndRaiseNode.getUncached().raiseOSErrorFromPosixException(null, e);
                } finally {
                    encapsulating.set(previousNode);
                }
            }
        }
        return windowsVersion;
    }

    @Override
    protected boolean isThreadAccessAllowed(Thread thread, boolean singleThreaded) {
        if (singleThreaded) {
            return super.isThreadAccessAllowed(thread, singleThreaded);
        }
        return true;
    }

    @Override
    protected void initializeMultiThreading(PythonContext context) {
        if (singleThreadedAssumption.isValid()) {
            singleThreadedAssumption.invalidate();
        }
        context.initializeMultiThreading();
    }

    @Override
    protected void initializeThread(PythonContext context, Thread thread) {
        context.attachThread(thread, threadState);
    }

    @Override
    protected void disposeThread(PythonContext context, Thread thread) {
        context.disposeThread(thread, false);
    }

    public Shape getEmptyShape() {
        return emptyShape;
    }

    public Shape getShapeForClass(PythonAbstractClass klass) {
        if (isSingleContext()) {
            return Shape.newBuilder(getEmptyShape()).dynamicType(klass).build();
        } else {
            return getEmptyShape();
        }
    }

    public static Shape getShapeForClassWithoutDict(PythonManagedClass klass) {
        return Shape.newBuilder(klass.getInstanceShape()).shapeFlags(PythonObject.HAS_SLOTS_BUT_NO_DICT_FLAG).build();
    }

    public Shape getBuiltinTypeInstanceShape(PythonBuiltinClassType type) {
        int ordinal = type.ordinal();
        Shape shape = builtinTypeInstanceShapes[ordinal];
        if (shape == null) {
            CompilerDirectives.transferToInterpreterAndInvalidate();
            shape = createBuiltinShape(type, ordinal);
        }
        return shape;
    }

    private Shape createBuiltinShape(PythonBuiltinClassType type, int ordinal) {
        Shape shape;
        Shape.DerivedBuilder shapeBuilder = Shape.newBuilder(getEmptyShape()).dynamicType(type);
        if (!type.isBuiltinWithDict()) {
            shapeBuilder.shapeFlags(PythonObject.HAS_SLOTS_BUT_NO_DICT_FLAG);
        }
        shape = shapeBuilder.build();
        VarHandle.storeStoreFence();
        builtinTypeInstanceShapes[ordinal] = shape;
        return shape;
    }

    public RootCallTarget getBuiltinSlotCallTarget(int index) {
        BuiltinFunctionRootNode rootNode = builtinSlotsRootNodes[index];
        assert rootNode != null : index;
        return rootNode.getCallTarget();
    }

    public BuiltinFunctionRootNode getBuiltinSlotRootNode(int index) {
        BuiltinFunctionRootNode rootNode = builtinSlotsRootNodes[index];
        assert rootNode != null : index;
        // Make sure the call target is initialized. There is bounded number of builtin slots root nodes,
        // so we do not take any special care of the conditional deopt in getCallTarget()
        rootNode.getCallTarget();
        return rootNode;
    }

    public void setBuiltinSlotRootNode(int index, BuiltinFunctionRootNode rootNode) {
        VarHandle.storeStoreFence();
        builtinSlotsRootNodes[index] = rootNode;
    }

    public RootCallTarget getCapiCallTarget(int index) {
        if (capiCallTargets == null) {
            return null;
        }
        return capiCallTargets[index];
    }

    public void setCapiCallTarget(int index, RootCallTarget ct) {
        CompilerAsserts.neverPartOfCompilation();
        if (capiCallTargets == null) {
            RootCallTarget[] callTargets = new RootCallTarget[PythonCextBuiltinRegistry.builtins.length];
            VarHandle.storeStoreFence();
            capiCallTargets = callTargets;
        }
        VarHandle.storeStoreFence();
        capiCallTargets[index] = ct;
    }

    public <T extends RootNode> T createCachedRootNode(Function<PythonLanguage, T> rootNodeFunction, Class<? extends Node> key) {
        assert !PythonOptions.detailedAssertionsEnabled() || RootNode.class.isAssignableFrom(key) || key.getConstructors().length <= 1;
        assert !PythonOptions.detailedAssertionsEnabled() || RootNode.class.isAssignableFrom(key) || key.getConstructors().length == 0 || key.getConstructors()[0].getParameterCount() == 0;
        return createCachedRootNodeUnsafe(rootNodeFunction, key, true);
    }

    public RootNode createCachedRootNode(Function<PythonLanguage, RootNode> rootNodeFunction, Enum<?> key) {
        return createCachedRootNodeUnsafe(rootNodeFunction, key, true);
    }

    public <T extends RootNode> T createCachedRootNode(Function<PythonLanguage, T> rootNodeFunction, Class<? extends Node> nodeClass, String key) {
        return createCachedRootNodeUnsafe(rootNodeFunction, true, nodeClass, key);
    }

    // Variant that should be called at most once per context, because it does not cache the root
    // node in single context mode
    public <T extends RootNode> T initBuiltinRootNode(Function<PythonLanguage, T> rootNodeFunction, Class<? extends Node> nodeClass, String key) {
        return createCachedRootNodeUnsafe(rootNodeFunction, false, nodeClass, key);
    }

    public RootNode createCachedRootNode(Function<PythonLanguage, RootNode> rootNodeFunction, Class<? extends Node> nodeClass, TruffleString key) {
        return createCachedRootNodeUnsafe(rootNodeFunction, true, nodeClass, key);
    }

    public RootNode createCachedRootNode(Function<PythonLanguage, RootNode> rootNodeFunction, Class<? extends Node> nodeClass, int key) {
        return createCachedRootNodeUnsafe(rootNodeFunction, true, nodeClass, key);
    }

    public <T extends RootNode> T createCachedRootNode(Function<PythonLanguage, T> rootNodeFunction, Class<? extends Node> nodeClass1, Class<?> nodeClass2, String name) {
        return createCachedRootNodeUnsafe(rootNodeFunction, true, nodeClass1, nodeClass2, name);
    }

    public <T extends RootNode> T createCachedRootNode(Function<PythonLanguage, T> rootNodeFunction, Class<? extends Node> nodeClass1, Class<?> nodeClass2, PythonBuiltinClassType type, String name) {
        return createCachedRootNodeUnsafe(rootNodeFunction, true, nodeClass1, nodeClass2, type, name);
    }

    public <T extends RootNode> T createCachedExternalFunWrapperRootNode(Function<PythonLanguage, T> rootNodeFunction,
                    Class<? extends Node> klass, Enum<?> signature, TruffleString name,
                    boolean doArgumentAndResultConversion, boolean isStatic) {
        return createCachedRootNodeUnsafe(rootNodeFunction, true, klass, signature, name, doArgumentAndResultConversion, isStatic);
    }

    public BuiltinFunctionRootNode createStructSeqIndexedMemberAccessCachedRootNode(Function<PythonLanguage, BuiltinFunctionRootNode> rootNodeFunction, int memberIndex) {
        return createCachedRootNodeUnsafe(rootNodeFunction, true, StructSequence.class, memberIndex);
    }

    public <T extends RootNode> T createCachedPropAccessRootNode(Function<PythonLanguage, T> rootNodeFunction, Class<?> nodeClass, String name, int type, int offset) {
        return createCachedRootNodeUnsafe(rootNodeFunction, true, nodeClass, name, type, offset);
    }

    private <T extends RootNode> T createCachedRootNodeUnsafe(Function<PythonLanguage, T> rootNodeFunction, Object key, boolean cacheInSingleContext) {
        CompilerAsserts.neverPartOfCompilation();
        if (cacheInSingleContext || !singleContext) {
            return getOrCreateCachedRootNode(rootNodeFunction, key);
        } else {
            return rootNodeFunction.apply(this);
        }
    }

    private <T extends RootNode> T createCachedRootNodeUnsafe(Function<PythonLanguage, T> rootNodeFunction, boolean cacheInSingleContext, Object... cacheKeys) {
        return createCachedRootNodeUnsafe(rootNodeFunction, Arrays.asList(cacheKeys), cacheInSingleContext);
    }

    @SuppressWarnings("unchecked")
    private <T extends RootNode> T getOrCreateCachedRootNode(Function<PythonLanguage, T> rootNodeFunction, Object key) {
        CompilerAsserts.neverPartOfCompilation();
        if (ImageInfo.inImageRuntimeCode()) {
            RootNode preinitialized = imageBuildtimeCachedRootNodes.get(key);
            if (preinitialized != null) {
                return (T) preinitialized;
            }
            return (T) runtimeCachedRootNodes.computeIfAbsent(key, k -> rootNodeFunction.apply(this));
        }
        if (ImageInfo.inImageBuildtimeCode()) {
            synchronized (imageBuildtimeCachedRootNodes) {
                RootNode cached = imageBuildtimeCachedRootNodes.get(key);
                if (cached == null) {
                    cached = rootNodeFunction.apply(this);
                    imageBuildtimeCachedRootNodes.put(key, cached);
                }
                return (T) cached;
            }
        }
        return (T) runtimeCachedRootNodes.computeIfAbsent(key, k -> rootNodeFunction.apply(this));
    }

    @Override
    protected void exitContext(PythonContext context, ExitMode exitMode, int exitCode) {
        if (context.getCApiContext() != null) {
            context.getCApiContext().exitCApiContext();
        }
        if (!PythonImageBuildOptions.WITHOUT_PLATFORM_ACCESS && !context.getEnv().isPreInitialization()) {
            // Reset signal handlers back to what they were
            PythonModule signalModule = context.lookupBuiltinModule(T__SIGNAL);
            if (signalModule != null) {
                SignalModuleBuiltins.resetSignalHandlers(signalModule);
            }
        }
    }

    private final Map<Node, InteropCallData> interopCallDataMap = Collections.synchronizedMap(new WeakHashMap<>());
    private final Map<Node, TruffleWeakReference<BoundaryCallData>> boundaryCallDataMap = Collections.synchronizedMap(new WeakHashMap<>());

    public static InteropCallData lookupInteropCallData(Node node) {
        CompilerAsserts.neverPartOfCompilation();
        PythonLanguage lang = get(node);
        return lang.interopCallDataMap.get(node);
    }

    public static BoundaryCallData lookupBoundaryCallData(Node node) {
        CompilerAsserts.neverPartOfCompilation();
        PythonLanguage lang = get(node);
        TruffleWeakReference<BoundaryCallData> ref = lang.boundaryCallDataMap.get(node);
        return ref != null ? ref.get() : null;
    }

    public static InteropCallData createInteropCallData(Node node) {
        CompilerAsserts.neverPartOfCompilation();
        return get(node).interopCallDataMap.computeIfAbsent(node, n -> new InteropCallData());
    }

    public static BoundaryCallData createBoundaryCallData(Node node) {
        CompilerAsserts.neverPartOfCompilation();
        PythonLanguage lang = get(node);
        final BoundaryCallData[] result = new BoundaryCallData[1];
        TruffleWeakReference<BoundaryCallData> ref = lang.boundaryCallDataMap.computeIfAbsent(node, n -> {
            BoundaryCallData r = new BoundaryCallData();
            result[0] = r;
            return new TruffleWeakReference<>(r);
        });
        if (result[0] == null) {
            // BoundaryCallData should have node set as its parent, so if we find something, the
            // referent must not be null, because what we used as search key has a strong reference
            // to its BoundaryCallData
            result[0] = ref.get();
            assert result[0] != null : node;
        }
        return result[0];
    }

    public Source getOrCreateSource(Function<Object, Source> rootNodeFunction, Object key) {
        CompilerAsserts.neverPartOfCompilation();
        return sourceCache.computeIfAbsent(key, rootNodeFunction);
    }

    public Source getOrCreateSourceWithContent(Source sourceWithoutContent) {
        if (sourceWithoutContent.hasCharacters()) {
            return sourceWithoutContent;
        }
        synchronized (originalSources) {
            Object original = originalSources.get(sourceWithoutContent);
            if (original instanceof Source originalSource) {
                return originalSource;
            }
            if (original instanceof TruffleFile originalFile) {
                Source source;
                try {
                    source = Source.newBuilder(ID, originalFile).name(sourceWithoutContent.getName()).internal(sourceWithoutContent.isInternal()).mimeType(MIME_TYPE).build();
                } catch (IOException | SecurityException | UnsupportedOperationException | IllegalArgumentException e) {
                    source = sourceWithoutContent;
                }
                originalSources.put(sourceWithoutContent, source);
                return source;
            }
            assert original == null;
            return sourceWithoutContent;
        }
    }

    public void registerOriginalFile(Source sourceWithoutContent, TruffleFile originalFile) {
        synchronized (originalSources) {
            originalSources.put(sourceWithoutContent, originalFile);
        }
    }

    public static PythonOS getPythonOS() {
        if (PythonOS.internalCurrent == PythonOS.PLATFORM_ANY) {
            if (ImageInfo.inImageBuildtimeCode()) {
                throw new RuntimeException("Native images with GraalPy are only supported on " + PythonOS.SUPPORTED_PLATFORMS + ".");
            }
            String emulated = get(null).getEngineOption(PythonOptions.UnsupportedPlatformEmulates);
            if (!emulated.isEmpty()) {
                switch (emulated) {
                    case "linux":
                        return PythonOS.PLATFORM_LINUX;
                    case "macos":
                        return PythonOS.PLATFORM_DARWIN;
                    case "windows":
                        return PLATFORM_WIN32;
                    default:
                        throw new UnsupportedPlatform("UnsupportedPlatformEmulates must be exactly one of \"linux\", \"macos\", or \"windows\"");
                }
            } else {
                throw new UnsupportedPlatform("This platform is not currently supported. " +
                                "Currently supported platforms are " + PythonOS.SUPPORTED_PLATFORMS + ". " +
                                "If you are running on one of these platforms and are receiving this error, that indicates a bug in this build of GraalPy. " +
                                "If you are running on a different platform and accept that any functionality that interacts with the system may be " +
                                "incorrect and Python native extensions will not work, you can specify the system property \"UnsupportedPlatformEmulates\" " +
                                "with a value of either \"linux\", \"macos\", or \"windows\" to continue further and have GraalPy behave as if it were running on " +
                                "the OS specified. Loading native libraries will not work and must be disabled using the context options. " +
                                "See https://www.graalvm.org/python/docs/ for details on GraalPy modules with both native and Java backends, " +
                                "and https://www.graalvm.org/truffle/javadoc/org/graalvm/polyglot/Context.Builder.html to learn about disallowing native access.");
            }
        }
        return PythonOS.internalCurrent;
    }

    public static void throwIfUnsupported(String msg) {
        if (PythonOS.isUnsupported()) {
            throw new UnsupportedPlatform(msg +
                            "\nThis point was reached as earlier platform checks were overridden using the system property UnsupportedPlatformEmulates");
        }
    }

    public static final class UnsupportedPlatform extends AbstractTruffleException {
        public UnsupportedPlatform(String msg) {
            super(msg);
        }

        private static final long serialVersionUID = 1L;
    }
}
