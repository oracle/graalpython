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
package com.oracle.graal.python.builtins.modules;

import static com.oracle.graal.python.PythonLanguage.GRAALVM_MAJOR;
import static com.oracle.graal.python.PythonLanguage.GRAALVM_MICRO;
import static com.oracle.graal.python.PythonLanguage.GRAALVM_MINOR;
import static com.oracle.graal.python.PythonLanguage.J_GRAALPYTHON_ID;
import static com.oracle.graal.python.PythonLanguage.MAGIC_NUMBER_BYTES;
import static com.oracle.graal.python.PythonLanguage.RELEASE_LEVEL;
import static com.oracle.graal.python.PythonLanguage.RELEASE_LEVEL_FINAL;
import static com.oracle.graal.python.builtins.modules.io.IONodes.T_WRITE;
import static com.oracle.graal.python.nodes.BuiltinNames.J_EXTEND;
import static com.oracle.graal.python.nodes.BuiltinNames.J___GRAALPYTHON__;
import static com.oracle.graal.python.nodes.BuiltinNames.T_FORMAT;
import static com.oracle.graal.python.nodes.BuiltinNames.T_MTIME;
import static com.oracle.graal.python.nodes.BuiltinNames.T_PYEXPAT;
import static com.oracle.graal.python.nodes.BuiltinNames.T_SHA3;
import static com.oracle.graal.python.nodes.BuiltinNames.T_SIZE;
import static com.oracle.graal.python.nodes.BuiltinNames.T__IMP;
import static com.oracle.graal.python.nodes.BuiltinNames.T___GRAALPYTHON__;
import static com.oracle.graal.python.nodes.BuiltinNames.T___MAIN__;
import static com.oracle.graal.python.nodes.SpecialAttributeNames.T___NAME__;
import static com.oracle.graal.python.nodes.SpecialMethodNames.T_INSERT;
import static com.oracle.graal.python.nodes.StringLiterals.T_COLON;
import static com.oracle.graal.python.nodes.StringLiterals.T_JAVA;
import static com.oracle.graal.python.nodes.StringLiterals.T_NATIVE;
import static com.oracle.graal.python.nodes.StringLiterals.T_PATH;
import static com.oracle.graal.python.nodes.StringLiterals.T_STRICT;
import static com.oracle.graal.python.nodes.StringLiterals.T_SURROGATEESCAPE;
import static com.oracle.graal.python.nodes.StringLiterals.T_UTF8;
import static com.oracle.graal.python.runtime.exception.PythonErrorType.ImportError;
import static com.oracle.graal.python.runtime.exception.PythonErrorType.SystemError;
import static com.oracle.graal.python.runtime.exception.PythonErrorType.TypeError;
import static com.oracle.graal.python.util.PythonUtils.ARRAY_ACCESSOR_LE;
import static com.oracle.graal.python.util.PythonUtils.TS_ENCODING;
import static com.oracle.graal.python.util.PythonUtils.toTruffleStringUncached;
import static com.oracle.graal.python.util.PythonUtils.tsLiteral;

import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.io.PrintWriter;
import java.lang.management.ManagementFactory;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;
import java.util.logging.Level;

import org.graalvm.nativeimage.ImageInfo;
import org.graalvm.polyglot.Value;
import org.graalvm.polyglot.proxy.ProxyExecutable;

import com.oracle.graal.python.PythonLanguage;
import com.oracle.graal.python.annotations.ArgumentClinic;
import com.oracle.graal.python.annotations.Builtin;
import com.oracle.graal.python.builtins.CoreFunctions;
import com.oracle.graal.python.builtins.Python3Core;
import com.oracle.graal.python.builtins.PythonBuiltinClassType;
import com.oracle.graal.python.builtins.PythonBuiltins;
import com.oracle.graal.python.builtins.modules.GraalPythonModuleBuiltinsFactory.DebugNodeFactory;
import com.oracle.graal.python.builtins.modules.cext.PythonCextCapsuleBuiltins;
import com.oracle.graal.python.builtins.objects.PNone;
import com.oracle.graal.python.builtins.objects.PythonAbstractObject;
import com.oracle.graal.python.builtins.objects.array.PArray;
import com.oracle.graal.python.builtins.objects.bytes.PBytes;
import com.oracle.graal.python.builtins.objects.bytes.PBytesLike;
import com.oracle.graal.python.builtins.objects.capsule.PyCapsule;
import com.oracle.graal.python.builtins.objects.cext.PythonAbstractNativeObject;
import com.oracle.graal.python.builtins.objects.cext.capi.CApiContext;
import com.oracle.graal.python.builtins.objects.cext.capi.GraalPyVarObject;
import com.oracle.graal.python.builtins.objects.cext.capi.PySequenceArrayWrapper.ToNativeStorageNode;
import com.oracle.graal.python.builtins.objects.cext.capi.transitions.CApiTransitions;
import com.oracle.graal.python.builtins.objects.cext.capi.transitions.CApiTransitions.CApiNativeStub;
import com.oracle.graal.python.builtins.objects.cext.capi.transitions.CApiTransitions.HandlePointerConverter;
import com.oracle.graal.python.builtins.objects.cext.capi.transitions.CApiTransitions.PythonObjectReference;
import com.oracle.graal.python.builtins.objects.cext.copying.NativeLibraryLocator;
import com.oracle.graal.python.builtins.objects.cext.copying.NativeLibraryToolException;
import com.oracle.graal.python.builtins.objects.cext.structs.CFields;
import com.oracle.graal.python.builtins.objects.cext.structs.CStructAccess;
import com.oracle.graal.python.builtins.objects.code.PCode;
import com.oracle.graal.python.builtins.objects.common.DynamicObjectStorage;
import com.oracle.graal.python.builtins.objects.common.EconomicMapStorage;
import com.oracle.graal.python.builtins.objects.common.EmptyStorage;
import com.oracle.graal.python.builtins.objects.common.HashingStorage;
import com.oracle.graal.python.builtins.objects.common.HashingStorageNodes.HashingStorageLen;
import com.oracle.graal.python.builtins.objects.common.SequenceNodes.GetSequenceStorageNode;
import com.oracle.graal.python.builtins.objects.common.SequenceStorageNodes;
import com.oracle.graal.python.builtins.objects.common.SequenceStorageNodes.GetInternalByteArrayNode;
import com.oracle.graal.python.builtins.objects.dict.PDict;
import com.oracle.graal.python.builtins.objects.exception.OSErrorEnum;
import com.oracle.graal.python.builtins.objects.exception.OSErrorEnum.ErrorAndMessagePair;
import com.oracle.graal.python.builtins.objects.exception.PBaseException;
import com.oracle.graal.python.builtins.objects.function.PArguments;
import com.oracle.graal.python.builtins.objects.function.PBuiltinFunction;
import com.oracle.graal.python.builtins.objects.function.PFunction;
import com.oracle.graal.python.builtins.objects.function.PKeyword;
import com.oracle.graal.python.builtins.objects.generator.PGenerator;
import com.oracle.graal.python.builtins.objects.list.PList;
import com.oracle.graal.python.builtins.objects.method.PBuiltinMethod;
import com.oracle.graal.python.builtins.objects.method.PMethod;
import com.oracle.graal.python.builtins.objects.module.PythonModule;
import com.oracle.graal.python.builtins.objects.object.PythonObject;
import com.oracle.graal.python.builtins.objects.set.PSet;
import com.oracle.graal.python.builtins.objects.str.StringUtils;
import com.oracle.graal.python.builtins.objects.tuple.PTuple;
import com.oracle.graal.python.lib.OsEnvironGetNode;
import com.oracle.graal.python.lib.PyNumberLongNode;
import com.oracle.graal.python.lib.PyObjectCallMethodObjArgs;
import com.oracle.graal.python.lib.PyObjectGetItem;
import com.oracle.graal.python.lib.PyObjectStrAsTruffleStringNode;
import com.oracle.graal.python.lib.PyTupleCheckNode;
import com.oracle.graal.python.nodes.ErrorMessages;
import com.oracle.graal.python.nodes.PConstructAndRaiseNode;
import com.oracle.graal.python.nodes.PRaiseNode;
import com.oracle.graal.python.nodes.arrow.ArrowArray;
import com.oracle.graal.python.nodes.arrow.ArrowSchema;
import com.oracle.graal.python.nodes.bytecode_dsl.PBytecodeDSLRootNode;
import com.oracle.graal.python.nodes.call.CallNode;
import com.oracle.graal.python.nodes.classes.IsSubtypeNode;
import com.oracle.graal.python.nodes.function.BuiltinFunctionRootNode;
import com.oracle.graal.python.nodes.function.PythonBuiltinBaseNode;
import com.oracle.graal.python.nodes.function.PythonBuiltinNode;
import com.oracle.graal.python.nodes.function.builtins.PythonBinaryBuiltinNode;
import com.oracle.graal.python.nodes.function.builtins.PythonBinaryClinicBuiltinNode;
import com.oracle.graal.python.nodes.function.builtins.PythonUnaryBuiltinNode;
import com.oracle.graal.python.nodes.function.builtins.PythonUnaryClinicBuiltinNode;
import com.oracle.graal.python.nodes.function.builtins.clinic.ArgumentClinicProvider;
import com.oracle.graal.python.nodes.object.GetClassNode;
import com.oracle.graal.python.nodes.object.GetOrCreateDictNode;
import com.oracle.graal.python.nodes.statement.AbstractImportNode;
import com.oracle.graal.python.nodes.util.CannotCastException;
import com.oracle.graal.python.nodes.util.CastToJavaLongLossyNode;
import com.oracle.graal.python.nodes.util.CastToJavaStringNode;
import com.oracle.graal.python.nodes.util.ToNativePrimitiveStorageNode;
import com.oracle.graal.python.pegparser.InputType;
import com.oracle.graal.python.runtime.ExecutionContext;
import com.oracle.graal.python.runtime.ExecutionContext.BoundaryCallContext;
import com.oracle.graal.python.runtime.ExecutionContext.InteropCallContext;
import com.oracle.graal.python.runtime.IndirectCallData.BoundaryCallData;
import com.oracle.graal.python.runtime.IndirectCallData.InteropCallData;
import com.oracle.graal.python.runtime.PythonContext;
import com.oracle.graal.python.runtime.PythonImageBuildOptions;
import com.oracle.graal.python.runtime.PythonOptions;
import com.oracle.graal.python.runtime.exception.ExceptionUtils;
import com.oracle.graal.python.runtime.exception.PException;
import com.oracle.graal.python.runtime.exception.PythonExitException;
import com.oracle.graal.python.runtime.nativeaccess.NativeMemory;
import com.oracle.graal.python.runtime.object.PFactory;
import com.oracle.graal.python.runtime.sequence.PSequence;
import com.oracle.graal.python.runtime.sequence.storage.SequenceStorage;
import com.oracle.graal.python.util.PythonUtils;
import com.oracle.truffle.api.CompilerAsserts;
import com.oracle.truffle.api.CompilerDirectives;
import com.oracle.truffle.api.CompilerDirectives.TruffleBoundary;
import com.oracle.truffle.api.RootCallTarget;
import com.oracle.truffle.api.TruffleFile;
import com.oracle.truffle.api.TruffleLanguage.Env;
import com.oracle.truffle.api.TruffleLogger;
import com.oracle.truffle.api.TruffleOptions;
import com.oracle.truffle.api.dsl.Bind;
import com.oracle.truffle.api.dsl.Cached;
import com.oracle.truffle.api.dsl.Cached.Exclusive;
import com.oracle.truffle.api.dsl.Fallback;
import com.oracle.truffle.api.dsl.GenerateNodeFactory;
import com.oracle.truffle.api.dsl.NeverDefault;
import com.oracle.truffle.api.dsl.NodeFactory;
import com.oracle.truffle.api.dsl.Specialization;
import com.oracle.truffle.api.frame.VirtualFrame;
import com.oracle.truffle.api.interop.ArityException;
import com.oracle.truffle.api.interop.InteropLibrary;
import com.oracle.truffle.api.interop.InvalidArrayIndexException;
import com.oracle.truffle.api.interop.TruffleObject;
import com.oracle.truffle.api.interop.UnknownIdentifierException;
import com.oracle.truffle.api.interop.UnsupportedMessageException;
import com.oracle.truffle.api.interop.UnsupportedTypeException;
import com.oracle.truffle.api.library.CachedLibrary;
import com.oracle.truffle.api.library.ExportLibrary;
import com.oracle.truffle.api.library.ExportMessage;
import com.oracle.truffle.api.nodes.Node;
import com.oracle.truffle.api.nodes.NodeUtil;
import com.oracle.truffle.api.nodes.RootNode;
import com.oracle.truffle.api.source.Source;
import com.oracle.truffle.api.strings.TruffleString;

@CoreFunctions(defineModule = J___GRAALPYTHON__, isEager = true)
public final class GraalPythonModuleBuiltins extends PythonBuiltins {
    private static final TruffleLogger LOGGER = PythonLanguage.getLogger(GraalPythonModuleBuiltins.class);

    private static final TruffleString T_PATH_HOOKS = tsLiteral("path_hooks");
    private static final TruffleString T_PATH_IMPORTER_CACHE = tsLiteral("path_importer_cache");
    private static final TruffleString T__RUN_MODULE_AS_MAIN = tsLiteral("_run_module_as_main");
    private static final TruffleString T_STDIO_ENCODING = tsLiteral("stdio_encoding");
    private static final TruffleString T_STDIO_ERROR = tsLiteral("stdio_error");

    @Override
    protected List<? extends NodeFactory<? extends PythonBuiltinBaseNode>> getNodeFactories() {
        return GraalPythonModuleBuiltinsFactory.getFactories();
    }

    @Override
    public void initialize(Python3Core core) {
        super.initialize(core);
        addBuiltinConstant("is_native", TruffleOptions.AOT);
        addBuiltinConstant("CapsuleType", PythonBuiltinClassType.Capsule);
        PythonContext ctx = core.getContext();
        PythonLanguage language = ctx.getLanguage();
        // Engine options: if they differ from the values baked into the pre-initialized context,
        // this `initialize` method is run again.
        addBuiltinConstant("is_forced_uncached_interpreter", language.getEngineOption(PythonOptions.ForceUncachedInterpreter));
        TruffleString encodingOpt = language.getEngineOption(PythonOptions.StandardStreamEncoding);
        TruffleString standardStreamEncoding = null;
        TruffleString standardStreamError = null;
        if (encodingOpt != null && !encodingOpt.isEmpty()) {
            TruffleString[] parts = StringUtils.split(encodingOpt, T_COLON, TruffleString.CodePointLengthNode.getUncached(), TruffleString.IndexOfStringNode.getUncached(),
                            TruffleString.SubstringNode.getUncached(), TruffleString.EqualNode.getUncached());
            if (parts.length > 0) {
                standardStreamEncoding = parts[0].isEmpty() ? T_UTF8 : parts[0];
                standardStreamError = parts.length > 1 && !parts[1].isEmpty() ? parts[1] : T_STRICT;
            }
        }
        if (standardStreamEncoding == null) {
            standardStreamEncoding = T_UTF8;
            standardStreamError = T_SURROGATEESCAPE;
        }

        if (LOGGER.isLoggable(Level.FINE)) {
            LOGGER.fine(String.format("Setting default stdio encoding to %s:%s", standardStreamEncoding, standardStreamError));
        }
        this.addBuiltinConstant(T_STDIO_ENCODING, standardStreamEncoding);
        this.addBuiltinConstant(T_STDIO_ERROR, standardStreamError);
        this.addBuiltinConstant("startup_wall_clock_ts", -1L);
        this.addBuiltinConstant("startup_nano", -1L);
        // we need these during core initialization, they are re-set in postInitialize
        postInitialize(core);
    }

    @Override
    public void postInitialize(Python3Core core) {
        super.postInitialize(core);
        PythonContext context = core.getContext();
        PythonModule mod = core.lookupBuiltinModule(T___GRAALPYTHON__);
        PythonLanguage language = context.getLanguage();
        if (!context.getEnv().isPreInitialization()) {
            mod.setAttribute(tsLiteral("home"), context.getLanguageHome());
        }
        mod.setAttribute(tsLiteral("in_preinitialization"), context.getEnv().isPreInitialization());
        TruffleString coreHome = context.getCoreHome();
        TruffleString stdlibHome = context.getStdlibHome();
        TruffleString capiHome = context.getCAPIHome();
        mod.setAttribute(tsLiteral("jython_emulation_enabled"), language.getEngineOption(PythonOptions.EmulateJython));
        mod.setAttribute(tsLiteral("host_import_enabled"), context.getEnv().isHostLookupAllowed());
        mod.setAttribute(tsLiteral("core_home"), coreHome);
        mod.setAttribute(tsLiteral("stdlib_home"), stdlibHome);
        mod.setAttribute(tsLiteral("capi_home"), capiHome);
        mod.setAttribute(tsLiteral("abi3t_enabled"), context.getOption(PythonOptions.EnableAbi3t));
        Object[] arr = convertToObjectArray(PythonOptions.getExecutableList(context));
        PList executableList = PFactory.createList(language, arr);
        mod.setAttribute(tsLiteral("executable_list"), executableList);
        mod.setAttribute(tsLiteral("venvlauncher_command"), context.getOption(PythonOptions.VenvlauncherCommand));
        mod.setAttribute(tsLiteral("ForeignType"), core.lookupType(PythonBuiltinClassType.ForeignObject));

        if (!context.getOption(PythonOptions.EnableDebuggingBuiltins)) {
            mod.setAttribute(tsLiteral("dump_truffle_ast"), PNone.NO_VALUE);
            mod.setAttribute(tsLiteral("compiler_bailout_for_tests"), PNone.NO_VALUE);
            mod.setAttribute(tsLiteral("tdebug"), PNone.NO_VALUE);
            mod.setAttribute(tsLiteral("set_storage_strategy"), PNone.NO_VALUE);
            mod.setAttribute(tsLiteral("get_storage_strategy"), PNone.NO_VALUE);
            mod.setAttribute(tsLiteral("storage_to_native"), PNone.NO_VALUE);
            mod.setAttribute(tsLiteral("dump_heap"), PNone.NO_VALUE);
            mod.setAttribute(tsLiteral("is_native_object"), PNone.NO_VALUE);
            mod.setAttribute(tsLiteral("get_handle_table_id"), PNone.NO_VALUE);
            mod.setAttribute(tsLiteral("is_strong_handle_table_ref"), PNone.NO_VALUE);
            mod.setAttribute(tsLiteral("has_id_reference"), PNone.NO_VALUE);
            mod.setAttribute(tsLiteral("clear_interop_type_registry"), PNone.NO_VALUE);
            mod.setAttribute(tsLiteral("foreign_number_list"), PNone.NO_VALUE);
            mod.setAttribute(tsLiteral("foreign_wrapper"), PNone.NO_VALUE);
        } else {
            mod.setAttribute(tsLiteral("interop_has_gil"), new InteropGilTester());
            mod.setAttribute(tsLiteral("is_single_context"), language.isSingleContext());
        }
        addBuiltinConstant("using_native_primitive_storage_strategy", context.getLanguage().getEngineOption(PythonOptions.UseNativePrimitiveStorageStrategy));
        if (PythonImageBuildOptions.WITHOUT_PLATFORM_ACCESS || !context.getOption(PythonOptions.RunViaLauncher)) {
            mod.setAttribute(tsLiteral("list_files"), PNone.NO_VALUE);
        }
    }

    @ExportLibrary(InteropLibrary.class)
    static class InteropGilTester implements TruffleObject {
        @ExportMessage
        boolean isExecutable() {
            return true;
        }

        @ExportMessage
        Object execute(Object[] args,
                        @Bind Node inliningTarget) {
            return PythonContext.get(inliningTarget).ownsGil();
        }
    }

    @TruffleBoundary
    TruffleString getStdIOEncoding() {
        return (TruffleString) getBuiltinConstant(T_STDIO_ENCODING);
    }

    @TruffleBoundary
    TruffleString getStdIOError() {
        return (TruffleString) getBuiltinConstant(T_STDIO_ERROR);
    }

    @Builtin(name = "run_interactive_hook")
    @GenerateNodeFactory
    abstract static class RunInteractiveHookNode extends PythonBuiltinNode {
        private static final TruffleString T_INTERACTIVEHOOK = tsLiteral("__interactivehook__");
        private static final TruffleString T_CPYTHON_RUN_INTERACTIVEHOOK = tsLiteral("cpython.run_interactivehook");

        @Specialization
        PNone run(VirtualFrame frame,
                        @Cached("createFor($node)") BoundaryCallData boundaryCallData) {
            Object saved = BoundaryCallContext.enter(frame, boundaryCallData);
            try {
                return runBoundary();
            } finally {
                BoundaryCallContext.exit(frame, boundaryCallData, saved);
            }
        }

        @TruffleBoundary
        private PNone runBoundary() {
            PythonContext context = getContext();
            Object hook = context.getSysModule().getAttribute(T_INTERACTIVEHOOK);
            if (hook != PNone.NO_VALUE) {
                try {
                    SysModuleBuiltins.AuditNode.auditUncached(T_CPYTHON_RUN_INTERACTIVEHOOK, hook);
                    CallNode.executeUncached(hook);
                } catch (PException e) {
                    reportHookFailure(context, e);
                }
            }
            return PNone.NONE;
        }

        private void reportHookFailure(PythonContext context, PException error) {
            Object exception = error.getEscapedException();
            PBaseException systemExit = exception instanceof PBaseException managedException &&
                            IsSubtypeNode.getUncached().execute(GetClassNode.executeUncached(exception), PythonBuiltinClassType.SystemExit) ? managedException : null;
            try {
                PyObjectCallMethodObjArgs.executeUncached(context.getStderr(), T_WRITE, ErrorMessages.FAILED_CALLING_INTERACTIVE_HOOK);
            } catch (PException ignored) {
                writeToStandardErr(context, ErrorMessages.FAILED_CALLING_INTERACTIVE_HOOK.toJavaStringUncached());
            }
            try {
                if (systemExit != null) {
                    ExceptionUtils.handleSystemExit(this, context, systemExit);
                }
                ExceptionUtils.printExceptionForLauncher(context, error);
            } catch (PException reportingError) {
                if (systemExit != null && !context.getOption(PythonOptions.AlwaysRunExcepthook)) {
                    throw reportingError;
                }
                writeToStandardErr(context, error.getMessage() + "\n");
                if (systemExit != null) {
                    throw new PythonExitException(this, 1);
                }
            }
        }

        private static void writeToStandardErr(PythonContext context, String message) {
            try {
                OutputStream stderr = context.getStandardErr();
                stderr.write(message.getBytes(StandardCharsets.UTF_8));
                stderr.flush();
            } catch (IOException ignored) {
                // A broken process stderr must not interrupt interactive startup.
            }
        }
    }

    /**
     * Entry point for executing a path using the launcher, e.g. {@code python foo.py}
     */
    @Builtin(name = "run_path")
    @GenerateNodeFactory
    abstract static class RunPathNode extends PythonBuiltinNode {

        public static final TruffleString T_RUNPY = tsLiteral("runpy");

        @Specialization
        PNone run(VirtualFrame frame,
                        @Cached("createFor($node)") BoundaryCallData boundaryCallData) {
            Object saved = BoundaryCallContext.enter(frame, boundaryCallData);
            try {
                return runBoundary();
            } finally {
                BoundaryCallContext.exit(frame, boundaryCallData, saved);
            }
        }

        @TruffleBoundary
        PNone runBoundary() {
            /*
             * This node handles the part of pymain_run_python where the filename is not null. The
             * other paths through pymain_run_python are handled in GraalPythonMain and the path
             * prepending is done in PythonLanguage in those other cases
             */
            PythonContext context = getContext();
            assert !context.getEnv().isPreInitialization();
            TruffleString inputFilePath = context.getOption(PythonOptions.InputFilePath);
            PythonModule sysModule = context.getSysModule();
            boolean needsMainImporter = !inputFilePath.isEmpty() && getImporter(sysModule, inputFilePath);
            if (needsMainImporter) {
                Object sysPath = sysModule.getAttribute(T_PATH);
                PyObjectCallMethodObjArgs.getUncached().execute(null, null, sysPath, T_INSERT, 0, inputFilePath);
            } else {
                // This is normally done by PythonLanguage, but is suppressed when we have a path
                // argument
                context.addSysPath0();
            }

            if (needsMainImporter) {
                runModule(T___MAIN__, false);
            } else {
                runFile(context, inputFilePath);
            }
            return PNone.NONE;
        }

        // Equivalent of CPython's pymain_run_file and pymain_run_stdin
        private void runFile(PythonContext context, TruffleString inputFilePath) {
            Source source;
            try {
                Source.SourceBuilder builder;
                if (inputFilePath.isEmpty()) {
                    // Reading from stdin
                    builder = Source.newBuilder(PythonLanguage.ID, new InputStreamReader(context.getStandardIn()), "<stdin>");
                } else {
                    TruffleFile file = context.getPublicTruffleFileRelaxed(inputFilePath);
                    builder = Source.newBuilder(PythonLanguage.ID, file);
                }
                builder = PythonLanguage.setPythonOptions(builder, InputType.FILE, -1, 0);
                source = builder.build();
                // TODO we should handle non-IO errors better
            } catch (IOException e) {
                ErrorAndMessagePair error = OSErrorEnum.fromException(e);
                String msg = String.format("%s: can't open file '%s': [Errno %d] %s\n", context.getOption(PythonOptions.Executable), inputFilePath, error.oserror.getNumber(), error.message);
                // CPython uses fprintf(stderr, ...)
                try {
                    context.getStandardErr().write(msg.getBytes(StandardCharsets.UTF_8));
                } catch (IOException ioException) {
                    // Ignore
                }
                // The exit value is hardcoded in CPython too
                throw new PythonExitException(this, 2);
            }
            PythonLanguage language = context.getLanguage();
            RootCallTarget callTarget = (RootCallTarget) context.getEnv().parsePublic(source);
            PCode code = PFactory.createCode(language, callTarget);
            Object[] arguments = PArguments.create();
            PArguments.setCodeObject(arguments, code);
            PythonModule mainModule = context.getMainModule();
            PDict mainDict = GetOrCreateDictNode.executeUncached(mainModule);
            PArguments.setGlobals(arguments, mainDict);
            PArguments.setSpecialArgument(arguments, mainDict);
            PArguments.setException(arguments, PException.NO_EXCEPTION);
            context.initializeMainModule(inputFilePath);
            Object state = ExecutionContext.IndirectCalleeContext.enter(context.getThreadState(language), arguments);
            try {
                callTarget.call(arguments);
            } finally {
                ExecutionContext.IndirectCalleeContext.exit(language, context, state);
            }
        }

        // Equivalent of CPython's pymain_run_module
        private static void runModule(TruffleString module, boolean setArgv0) {
            Object runpy = AbstractImportNode.importModule(T_RUNPY);
            PyObjectCallMethodObjArgs.executeUncached(runpy, T__RUN_MODULE_AS_MAIN, module, setArgv0);
        }

        // Equivalent of CPython's pymain_get_importer, but returns a boolean
        private static boolean getImporter(PythonModule sysModule, TruffleString inputFilePath) {
            Object importer = null;
            Object pathHooks = sysModule.getAttribute(T_PATH_HOOKS);
            Object pathImporterCache = sysModule.getAttribute(T_PATH_IMPORTER_CACHE);
            if (pathHooks instanceof PList pathHooksList && pathImporterCache instanceof PDict pathImporterCacheDict) {
                importer = pathImporterCacheDict.getItem(inputFilePath);
                if (importer == null) {
                    /* set path_importer_cache[p] to None to avoid recursion */
                    pathImporterCacheDict.setItem(inputFilePath, PNone.NONE);
                    SequenceStorage storage = pathHooksList.getSequenceStorage();
                    Object[] hooks = SequenceStorageNodes.GetInternalObjectArrayNode.executeUncached(storage);
                    int numHooks = storage.length();
                    for (int i = 0; i < numHooks; i++) {
                        try {
                            importer = CallNode.executeUncached(hooks[i], inputFilePath);
                            break;
                        } catch (PException e) {
                            if (!IsSubtypeNode.getUncached().execute(GetClassNode.executeUncached(e.getUnreifiedException()), ImportError)) {
                                throw e;
                            }
                        }
                    }
                    if (importer != null) {
                        pathImporterCacheDict.setItem(inputFilePath, importer);
                    }
                }
            }
            return importer != null && importer != PNone.NONE;
        }
    }

    private static Object[] convertToObjectArray(TruffleString[] arr) {
        Object[] objectArr = new Object[arr.length];
        System.arraycopy(arr, 0, objectArr, 0, arr.length);
        return objectArr;
    }

    @Builtin(name = "compile_import_source", minNumOfPositionalArgs = 2, parameterNames = {"source", "filename"})
    @ArgumentClinic(name = "filename", conversion = ArgumentClinic.ClinicConversion.TString)
    @GenerateNodeFactory
    abstract static class CompileImportSourceNode extends PythonBinaryClinicBuiltinNode {
        @Specialization
        static Object compile(VirtualFrame frame, PBytes source, TruffleString filename,
                        @Bind Node inliningTarget,
                        @Bind PythonContext context,
                        @Cached GetInternalByteArrayNode getBytes,
                        @Cached("createFor($node)") BoundaryCallData boundaryCallData) {
            byte[] bytes = getBytes.execute(inliningTarget, source.getSequenceStorage());
            Object saved = BoundaryCallContext.enter(frame, boundaryCallData);
            try {
                return compile(source, filename, bytes, source.getSequenceStorage().length(), context);
            } finally {
                BoundaryCallContext.exit(frame, boundaryCallData, saved);
            }
        }

        @TruffleBoundary
        private static PCode compile(PBytes source, TruffleString filename, byte[] bytes, int bytesLen, PythonContext context) {
            TruffleString sourceText = BuiltinFunctions.CompileNode.doDecodeSource(context, source, filename, bytes, bytesLen);
            RootCallTarget callTarget = (RootCallTarget) context.getLanguage().cacheSourceTarget(filename, sourceText, InputType.FILE, -1, 0, () -> {
                // The import source cache owns the lifetime of this call target, so avoid the Truffle cache.
                Source truffleSource = PythonLanguage.newSource(context, sourceText, filename, true, InputType.FILE, -1, 0, false);
                return context.getEnv().parsePublic(truffleSource);
            });
            return BuiltinFunctions.CompileNode.wrapRootCallTarget(callTarget, filename);
        }

        @Override
        protected ArgumentClinicProvider getArgumentClinic() {
            return GraalPythonModuleBuiltinsClinicProviders.CompileImportSourceNodeClinicProviderGen.INSTANCE;
        }
    }

    @Builtin(name = "load_bytecode_file", minNumOfPositionalArgs = 3)
    @GenerateNodeFactory
    abstract static class LoadBytecodeFileNode extends PythonBuiltinNode {

        static final TruffleString T_CHECK_HASH_BASED_PYCS = tsLiteral("check_hash_based_pycs");
        static final TruffleString T__BOOTSTRAP = tsLiteral("_bootstrap");
        public static final TruffleString T__VERBOSE_MESSAGE = tsLiteral("_verbose_message");
        public static final TruffleString MESSAGE = tsLiteral("'{} matches {}'");

        @Specialization
        static Object doit(VirtualFrame frame, Object bytecodePath, Object sourcePath, Object statResult,
                        @Bind Node inliningTarget,
                        @Bind PythonContext context,
                        @Cached("createFor($node)") BoundaryCallData boundaryCallData) {
            Object savedState = BoundaryCallContext.enter(frame, boundaryCallData);
            try {
                return doLoadBytecodeFile(bytecodePath, sourcePath, statResult, inliningTarget, context);
            } finally {
                BoundaryCallContext.exit(frame, boundaryCallData, savedState);
            }
        }

        @TruffleBoundary
        private static Object doLoadBytecodeFile(Object bytecodePath, Object sourcePath, Object statResult, Node inliningTarget, PythonContext context) {
            /*
             * This builtin is used to load a bytecode file (.pyc) in a way that we can trust that
             * it really comes from that file. It enables unloading serialized DSL bytecode from
             * memory, so that it can be reparsed later from the same file. It also provides the
             * cache key for CallTarget cache in multicontext mode.
             */
            try {
                // get_data
                TruffleString strBytecodePath = PyObjectStrAsTruffleStringNode.executeUncached(bytecodePath);
                TruffleFile bytecodeFile = context.getPublicTruffleFileRelaxed(strBytecodePath).getAbsoluteFile().normalize();
                byte[] bytes = bytecodeFile.readAllBytes();
                // _classify_pyc
                if (bytes.length < 16 || !Arrays.equals(bytes, 0, 4, MAGIC_NUMBER_BYTES, 0, 4)) {
                    return PNone.NONE;
                }
                int flags = ARRAY_ACCESSOR_LE.getInt(bytes, 4);
                if ((flags & ~0b11) != 0) {
                    return PNone.NONE;
                }
                long cacheKey;
                boolean hashBased = (flags & 0b1) != 0;
                // Note that mtime-based validation is the default, hashing is opt-in
                if (hashBased) {
                    boolean checkSource = (flags & 0b10) != 0;
                    cacheKey = ARRAY_ACCESSOR_LE.getLong(bytes, 8);
                    String checkHashBasedPycs = "";
                    try {
                        checkHashBasedPycs = CastToJavaStringNode.getUncached().execute(context.lookupBuiltinModule(T__IMP).getAttribute(T_CHECK_HASH_BASED_PYCS));
                    } catch (CannotCastException e) {
                        // ignore
                    }
                    if (!checkHashBasedPycs.equals("never") && (checkSource || checkHashBasedPycs.equals("always"))) {
                        // get_data
                        TruffleString strSourcePath = PyObjectStrAsTruffleStringNode.executeUncached(sourcePath);
                        TruffleFile sourceFile = context.getEnv().getPublicTruffleFile(strSourcePath.toJavaStringUncached()).getAbsoluteFile().normalize();
                        byte[] sourceBytes = sourceFile.readAllBytes();
                        long rawMagicNumber = Integer.toUnsignedLong(ARRAY_ACCESSOR_LE.getInt(MAGIC_NUMBER_BYTES, 0));
                        long sourceHash = ARRAY_ACCESSOR_LE.getLong(ImpModuleBuiltins.SourceHashNode.hashSource(rawMagicNumber, sourceBytes, sourceBytes.length), 0);
                        // _validate_hash_pyc
                        if (cacheKey != sourceHash) {
                            return PNone.NONE;
                        }
                    }
                } else {
                    // _validate_timestamp_pyc
                    Object mTimeObj = PyNumberLongNode.executeUncached(PyObjectGetItem.executeUncached(statResult, T_MTIME));
                    long mTime = CastToJavaLongLossyNode.executeUncached(mTimeObj);
                    if (Integer.toUnsignedLong(ARRAY_ACCESSOR_LE.getInt(bytes, 8)) != (mTime & 0xFFFFFFFFL)) {
                        return PNone.NONE;
                    }
                    Object sizeObj = PyObjectGetItem.executeUncached(statResult, T_SIZE);
                    if (sizeObj != PNone.NONE) {
                        long size = CastToJavaLongLossyNode.executeUncached(sizeObj);
                        if (Integer.toUnsignedLong(ARRAY_ACCESSOR_LE.getInt(bytes, 12)) != (size & 0xFFFFFFFFL)) {
                            return PNone.NONE;
                        }
                    }
                    cacheKey = ARRAY_ACCESSOR_LE.getLong(bytes, 8);
                }
                if (context.getOption(PythonOptions.VerboseFlag)) {
                    PythonModule bootstrap = context.lookupBuiltinModule(T__BOOTSTRAP);
                    if (bootstrap != null) {
                        Object message = PyObjectCallMethodObjArgs.executeUncached(MESSAGE, T_FORMAT, bytecodePath, sourcePath);
                        CallNode.executeUncached(bootstrap.getAttribute(T__VERBOSE_MESSAGE), message);
                    }
                }
                TruffleFile sourceFile = null;
                if (sourcePath != PNone.NONE) {
                    try {
                        TruffleString strSourcePath = PyObjectStrAsTruffleStringNode.executeUncached(sourcePath);
                        sourceFile = context.getPublicTruffleFileRelaxed(strSourcePath).getAbsoluteFile().normalize();
                    } catch (SecurityException | UnsupportedOperationException | IllegalArgumentException ignored) {
                        // Fall back to Marshal's empty source.
                    }
                }
                return MarshalModuleBuiltins.fromBytecodeFile(context.getLanguage(), bytecodeFile, sourceFile, bytes, 16, bytes.length - 16, cacheKey);
            } catch (MarshalModuleBuiltins.Marshal.MarshalError me) {
                throw PRaiseNode.raiseStatic(inliningTarget, me.type, me.message, me.arguments);
            } catch (IOException | SecurityException | UnsupportedOperationException | IllegalArgumentException e) {
                LOGGER.fine(() -> PythonUtils.formatJString("Failed to load bytecode file using load_bytecode_file: %s", e));
                return PNone.NONE;
            }
        }
    }

    @Builtin(name = "read_file", minNumOfPositionalArgs = 1)
    @GenerateNodeFactory
    public abstract static class ReadFileNode extends PythonUnaryBuiltinNode {
        @Specialization
        static PBytes doString(VirtualFrame frame, Object filenameObj,
                        @Bind Node inliningTarget,
                        @Bind PythonContext context,
                        @Cached CastToJavaStringNode castToStringNode,
                        @Cached PConstructAndRaiseNode.Lazy constructAndRaiseNode) {
            try {
                String filename = castToStringNode.execute(filenameObj);
                TruffleFile file = context.getPublicTruffleFileRelaxed(filename, PythonLanguage.T_DEFAULT_PYTHON_EXTENSIONS);
                byte[] bytes = file.readAllBytes();
                return PFactory.createBytes(context.getLanguage(inliningTarget), bytes);
            } catch (Exception ex) {
                ErrorAndMessagePair errAndMsg = OSErrorEnum.fromException(ex);
                throw constructAndRaiseNode.get(inliningTarget).raiseOSError(frame, errAndMsg.oserror.getNumber(), errAndMsg.message);
            }
        }
    }

    @Builtin(name = "dump_truffle_ast", minNumOfPositionalArgs = 1)
    @GenerateNodeFactory
    public abstract static class DumpTruffleAstNode extends PythonUnaryBuiltinNode {
        @Specialization
        @TruffleBoundary
        public TruffleString doIt(Object object) {
            if (object instanceof PFunction func) {
                return toTruffleStringUncached(NodeUtil.printTreeToString(func.getCode().getRootNode()));
            }
            if (object instanceof PBuiltinFunction func) {
                return toTruffleStringUncached(NodeUtil.printTreeToString(func.getFunctionRootNode()));
            }
            if (object instanceof PMethod method) {
                return doIt(method.getFunction());
            }
            if (object instanceof PBuiltinMethod method) {
                return doIt(method.getBuiltinFunction());
            }
            if (object instanceof PGenerator gen) {
                return toTruffleStringUncached(NodeUtil.printTreeToString(gen.getCurrentCallTarget().getRootNode()));
            }
            if (object instanceof PCode code) {
                return toTruffleStringUncached(NodeUtil.printTreeToString(code.getRootNode()));
            }
            return toTruffleStringUncached("truffle ast dump not supported for " + object.toString());
        }
    }

    @Builtin(name = "current_import", minNumOfPositionalArgs = 0)
    @GenerateNodeFactory
    public abstract static class CurrentImport extends PythonBuiltinNode {
        @Specialization
        TruffleString doIt() {
            return getContext().getCurrentImport();
        }
    }

    @Builtin(name = "blackhole", minNumOfPositionalArgs = 1, maxNumOfPositionalArgs = 1)
    @GenerateNodeFactory
    public abstract static class Blackhole extends PythonUnaryBuiltinNode {
        @Specialization
        Object doBoolean(boolean value) {
            CompilerDirectives.blackhole(value);
            return PNone.NONE;
        }

        @Specialization
        Object doInt(int value) {
            CompilerDirectives.blackhole(value);
            return PNone.NONE;
        }

        @Specialization
        Object doLong(long value) {
            CompilerDirectives.blackhole(value);
            return PNone.NONE;
        }

        @Specialization
        Object doDouble(double value) {
            CompilerDirectives.blackhole(value);
            return PNone.NONE;
        }

        // Replace primitive specializations once a generic value is encountered.
        @Specialization(replaces = {"doBoolean", "doInt", "doLong", "doDouble"})
        Object doObject(Object value) {
            CompilerDirectives.blackhole(value);
            return PNone.NONE;
        }
    }

    @Builtin(name = "compiler_bailout_for_tests", minNumOfPositionalArgs = 0)
    @GenerateNodeFactory
    public abstract static class CompilerBailoutForTests extends PythonBuiltinNode {
        @Specialization
        Object doIt() {
            CompilerDirectives.bailout("test bailout requested by compiler_bailout_for_tests");
            return PNone.NONE;
        }
    }

    @Builtin(name = "tdebug", takesVarArgs = true)
    @GenerateNodeFactory
    public abstract static class DebugNode extends PythonBuiltinNode {

        public abstract Object execute(Object[] args);

        @TruffleBoundary
        public static Object tdebug(PythonContext context, Object[] args) {
            PrintWriter stdout = new PrintWriter(context.getStandardOut());
            for (int i = 0; i < args.length; i++) {
                stdout.println(args[i]);
            }
            stdout.flush();
            return PNone.NONE;
        }

        @Specialization
        public Object doIt(Object[] args) {
            return tdebug(getContext(), args);
        }

        @NeverDefault
        public static DebugNode create() {
            return DebugNodeFactory.create(null);
        }
    }

    @Builtin(name = "indirect_call_tester", minNumOfPositionalArgs = 2)
    @GenerateNodeFactory
    public abstract static class IndirectCallTesterNode extends PythonBinaryBuiltinNode {
        // Synchronize with constants of the same name in Python tests
        static final int TYPE_INDIRECT_BOUNDARY = 1;
        static final int TYPE_INDIRECT_INTEROP_CALL = 2;
        static final int TYPE_INDIRECT_INTEROP = 3;
        static final int TYPE_INDIRECT_BOUNDARY_UNCACHED_INTEROP = 4;

        @Specialization(guards = "type == TYPE_INDIRECT_BOUNDARY")
        public Object doBoundary(VirtualFrame frame, Object arg, int type,
                        @Exclusive @Cached("createFor($node)") BoundaryCallData boundaryCallData) {
            Object state = BoundaryCallContext.enter(frame, boundaryCallData);
            try {
                return truffleBoundaryCall(arg);
            } finally {
                BoundaryCallContext.exit(frame, boundaryCallData, state);
            }
        }

        @Specialization(guards = "type == TYPE_INDIRECT_INTEROP_CALL")
        public Object doInteropCall(VirtualFrame frame, Object arg, int type,
                        @Cached CallNode callNode) {
            Object hostFun = ForwardingExecutable.asGuestObject(this);
            return callNode.execute(frame, hostFun, arg);
        }

        @Specialization(guards = "type == TYPE_INDIRECT_INTEROP")
        public Object doInterop(VirtualFrame frame, Object arg, int type,
                        @Exclusive @Cached("createFor($node)") InteropCallData callData,
                        @CachedLibrary(limit = "1") InteropLibrary interop) {
            Object hostFun = ForwardingExecutable.asGuestObject(this);
            Object state = InteropCallContext.enter(frame, this, callData);
            try {
                return interop.execute(hostFun, arg);
            } catch (UnsupportedTypeException | ArityException | UnsupportedMessageException e) {
                throw CompilerDirectives.shouldNotReachHere(e);
            } finally {
                InteropCallContext.exit(frame, this, callData, state);
            }
        }

        @Specialization(guards = "type == TYPE_INDIRECT_BOUNDARY_UNCACHED_INTEROP")
        public Object doBoundaryInterop(VirtualFrame frame, Object arg, int type,
                        @Exclusive @Cached("createFor($node)") BoundaryCallData boundaryCallData) {
            Object hostFun = ForwardingExecutable.asGuestObject(this);
            Object state = BoundaryCallContext.enter(frame, boundaryCallData);
            try {
                return truffleBoundaryInteropCall(hostFun, arg);
            } finally {
                BoundaryCallContext.exit(frame, boundaryCallData, state);
            }
        }

        @TruffleBoundary
        private Object truffleBoundaryCall(Object arg) {
            return CallNode.executeUncached(arg);
        }

        @TruffleBoundary
        private Object truffleBoundaryInteropCall(Object callable, Object arg) {
            try {
                return InteropLibrary.getUncached().execute(callable, arg);
            } catch (UnsupportedTypeException | ArityException | UnsupportedMessageException e) {
                throw CompilerDirectives.shouldNotReachHere(e);
            }
        }

        public static final class ForwardingExecutable implements ProxyExecutable {
            static Object asGuestObject(Node n) {
                return PythonContext.get(n).getEnv().asGuestValue(new ForwardingExecutable());
            }

            @Override
            public Object execute(Value... arguments) {
                return arguments[0].execute();
            }
        }
    }

    @Builtin(name = "was_stack_walk", minNumOfPositionalArgs = 1)
    @GenerateNodeFactory
    public abstract static class WasStackWalkNode extends PythonUnaryBuiltinNode {
        @TruffleBoundary
        @Specialization
        @SuppressWarnings("AssertWithSideEffects")
        public Object doBoundary(Object value) {
            boolean assertionsEnabled = false;
            assert assertionsEnabled = true;
            if (!assertionsEnabled) {
                // None indicates that assertions are disabled and this functionality is not
                // available
                return PNone.NONE;
            }

            boolean prev = PythonContext.get(this).wasStackWalk;
            if (value instanceof Boolean b) {
                PythonContext.get(this).wasStackWalk = b;
            }
            return prev;
        }
    }

    @Builtin(name = "builtin", minNumOfPositionalArgs = 1)
    @GenerateNodeFactory
    public abstract static class BuiltinNode extends PythonUnaryBuiltinNode {
        @Specialization
        public Object doIt(VirtualFrame frame, PFunction func,
                        @Bind Node inliningTarget,
                        @Bind PythonContext context,
                        @Cached PyObjectGetItem getItem) {
            PFunction builtinFunc = convertToBuiltin(func);
            PythonObject globals = func.getGlobals();
            PythonModule builtinModule;
            if (globals instanceof PythonModule) {
                builtinModule = (PythonModule) globals;
            } else {
                TruffleString moduleName = (TruffleString) getItem.execute(frame, inliningTarget, globals, T___NAME__);
                builtinModule = context.lookupBuiltinModule(moduleName);
                assert builtinModule != null;
            }
            return PFactory.createBuiltinMethod(context.getLanguage(inliningTarget), builtinModule, builtinFunc);
        }

        @TruffleBoundary
        public synchronized PFunction convertToBuiltin(PFunction func) {
            RootNode rootNode = func.getCode().getRootNode();
            if (rootNode instanceof PBytecodeDSLRootNode r) {
                r.setPythonInternal(true);
            }
            func.setBuiltin(true);
            return func;
        }
    }

    @Builtin(name = "builtin_method", minNumOfPositionalArgs = 1)
    @GenerateNodeFactory
    public abstract static class BuiltinMethodNode extends PythonUnaryBuiltinNode {
        @Specialization
        public Object doIt(PFunction func) {
            RootNode rootNode = func.getCode().getRootNode();
            if (rootNode instanceof PBytecodeDSLRootNode r) {
                r.setPythonInternal(true);
            }
            return func;
        }
    }

    @Builtin(name = "determine_system_toolchain", maxNumOfPositionalArgs = 1)
    @GenerateNodeFactory
    public abstract static class DetermineSystemToolchain extends PythonUnaryBuiltinNode {
        /**
         * This is derived from {@code distutils.unixccompiler._is_gcc}
         */
        private static final String[] C_COMPILER_PRECEDENCE = {"gcc", "clang"};
        private static final String[] CXX_COMPILER_PRECEDENCE = {"g++", "clang++"};

        private static final PKeyword[] GENERIC_TOOLCHAIN = {
                        new PKeyword(tsLiteral("CC"), tsLiteral("cc")),
                        new PKeyword(tsLiteral("CXX"), tsLiteral("c++")),
                        new PKeyword(tsLiteral("AR"), tsLiteral("ar")),
                        new PKeyword(tsLiteral("RANLIB"), tsLiteral("ranlib")),
                        new PKeyword(tsLiteral("LD"), tsLiteral("ld")),
                        new PKeyword(tsLiteral("NM"), tsLiteral("nm"))
        };

        @Specialization
        static PDict doGeneric(VirtualFrame frame, @SuppressWarnings("unused") Object unused,
                        @Bind PythonLanguage language,
                        @Cached("createFor($node)") BoundaryCallData boundaryCallData) {
            return PFactory.createDict(language, fromToolchain(frame, boundaryCallData));
        }

        private static PKeyword[] fromToolchain(VirtualFrame frame, BoundaryCallData boundaryCallData) {
            Object saved = BoundaryCallContext.enter(frame, boundaryCallData);
            try {
                return fromToolchainBoundary();
            } finally {
                BoundaryCallContext.exit(frame, boundaryCallData, saved);
            }
        }

        @TruffleBoundary
        private static PKeyword[] fromToolchainBoundary() {
            PKeyword[] result = GENERIC_TOOLCHAIN;
            int id = which();
            if (id >= 0) {
                assert id < C_COMPILER_PRECEDENCE.length;
                result = Arrays.copyOf(GENERIC_TOOLCHAIN, GENERIC_TOOLCHAIN.length);
                result[0] = new PKeyword(tsLiteral("CC"), tsLiteral(C_COMPILER_PRECEDENCE[id]));
                result[1] = new PKeyword(tsLiteral("CXX"), tsLiteral(CXX_COMPILER_PRECEDENCE[id]));
            }
            return result;
        }

        private static int which() {
            CompilerAsserts.neverPartOfCompilation();
            Env env = PythonContext.get(null).getEnv();
            TruffleString tspath = OsEnvironGetNode.lookupUncached(T_PATH);
            if (tspath == null) {
                return -1;
            }
            String path = tspath.toJavaStringUncached();
            if (path != null) {
                for (int i = 0; i < C_COMPILER_PRECEDENCE.length; i++) {
                    int last = 0;
                    for (int j = path.indexOf(env.getPathSeparator()); j != -1; j = path.indexOf(env.getPathSeparator(), last)) {
                        try {
                            if (env.getPublicTruffleFile(path.substring(last, j)).resolve(C_COMPILER_PRECEDENCE[i]).isExecutable()) {
                                return i;
                            }
                        } catch (UnsupportedOperationException | IllegalArgumentException e) {
                            // skip
                        }
                        /*
                         * next start is the char after the separator because we have "path0:path1"
                         * and 'i' points to ':'
                         */
                        last = j + 1;
                    }
                }
            }
            return -1;
        }
    }

    @Builtin(name = "native_access_is_available", minNumOfPositionalArgs = 0)
    @GenerateNodeFactory
    public abstract static class NativeAccessNode extends PythonBuiltinNode {
        @TruffleBoundary
        @Specialization
        static boolean isAvailable(@Bind PythonContext context) {
            return context.isNativeAccessAllowed();
        }
    }

    @Builtin(name = "posix_module_backend", minNumOfPositionalArgs = 0)
    @GenerateNodeFactory
    public abstract static class PosixModuleBackendNode extends PythonBuiltinNode {
        @Specialization
        TruffleString posixModuleBackend() {
            return getPosixSupport().getBackend();
        }
    }

    @Builtin(name = "zlib_module_backend", minNumOfPositionalArgs = 0)
    @GenerateNodeFactory
    public abstract static class ZlibModuleBackendNode extends PythonBuiltinNode {
        @Specialization
        TruffleString zlibModuleBackend() {
            return getContext().getNativeZlibSupport().isAvailable() ? T_NATIVE : T_JAVA;
        }
    }

    @Builtin(name = "sha3_module_backend", minNumOfPositionalArgs = 0)
    @GenerateNodeFactory
    public abstract static class Sha3ModuleBackendNode extends PythonBuiltinNode {
        @Specialization
        TruffleString sha3ModuleBackend() {
            return getContext().lookupBuiltinModule(T_SHA3) == null ? T_NATIVE : T_JAVA;
        }
    }

    @Builtin(name = "pyexpat_module_backend", minNumOfPositionalArgs = 0)
    @GenerateNodeFactory
    public abstract static class PyExpatModuleBackendNode extends PythonBuiltinNode {
        @Specialization
        TruffleString pyexpatModuleBackend() {
            return getContext().lookupBuiltinModule(T_PYEXPAT) == null ? T_NATIVE : T_JAVA;
        }
    }

    @Builtin(name = "time_millis", minNumOfPositionalArgs = 0, maxNumOfPositionalArgs = 1, doc = "Like time.time() but in milliseconds resolution.")
    @GenerateNodeFactory
    public abstract static class TimeMillis extends PythonUnaryBuiltinNode {
        @Specialization
        @TruffleBoundary
        static long doIt(@SuppressWarnings("unused") Object dummy) {
            return System.currentTimeMillis();
        }
    }

    // Internal builtin used for testing: changes strategy of newly allocated set or map
    @Builtin(name = "set_storage_strategy", minNumOfPositionalArgs = 2)
    @GenerateNodeFactory
    public abstract static class SetStorageStrategyNode extends PythonBinaryBuiltinNode {
        @Specialization
        @TruffleBoundary
        Object doSet(PSet set, TruffleString strategyName) {
            validate(set.getDictStorage());
            set.setDictStorage(getStrategy(strategyName, getLanguage()));
            return set;
        }

        @Specialization
        @TruffleBoundary
        Object doDict(PDict dict, TruffleString strategyName) {
            validate(dict.getDictStorage());
            dict.setDictStorage(getStrategy(strategyName, getLanguage()));
            return dict;
        }

        private HashingStorage getStrategy(TruffleString tname, PythonLanguage lang) {
            String name = tname.toJavaStringUncached();
            switch (name) {
                case "empty":
                    return EmptyStorage.INSTANCE;
                case "dynamicobject":
                    return new DynamicObjectStorage(lang);
                case "economicmap":
                    return EconomicMapStorage.create();
                default:
                    throw PRaiseNode.raiseStatic(this, PythonBuiltinClassType.ValueError, ErrorMessages.UNKNOWN_STORAGE_STRATEGY);
            }
        }

        private void validate(HashingStorage dictStorage) {
            if (HashingStorageLen.executeUncached(dictStorage) != 0) {
                throw PRaiseNode.raiseStatic(this, PythonBuiltinClassType.ValueError, ErrorMessages.SHOULD_BE_USED_ONLY_NEW_SETS);
            }
        }
    }

    @Builtin(name = "get_storage_strategy", minNumOfPositionalArgs = 1)
    @GenerateNodeFactory
    public abstract static class GetStorageStrategyNode extends PythonUnaryBuiltinNode {
        @Specialization
        @TruffleBoundary
        static TruffleString doSet(Object object,
                        @Bind Node inliningTarget,
                        @Cached PyTupleCheckNode tupleCheckNode) {
            if (tupleCheckNode.isTupleOrList(inliningTarget, object)) {
                SequenceStorage sequenceStorage = GetSequenceStorageNode.executeUncached(object);
                return PythonUtils.toTruffleStringUncached(sequenceStorage.getClass().getSimpleName());
            }
            throw PRaiseNode.raiseStatic(inliningTarget, PythonBuiltinClassType.TypeError, ErrorMessages.BAD_ARG_TO_INTERNAL_FUNC);
        }
    }

    @Builtin(name = "storage_to_native", minNumOfPositionalArgs = 1)
    @GenerateNodeFactory
    abstract static class StorageToNative extends PythonUnaryBuiltinNode {

        @TruffleBoundary
        @Specialization
        static Object doGeneric(Object object,
                        @Bind Node inliningTarget,
                        @Cached PyTupleCheckNode tupleCheckNode) {
            if (object instanceof PArray array) {
                array.setSequenceStorage(ToNativeStorageNode.executeUncached(array.getSequenceStorage(), true));
            } else if (object instanceof PSequence sequence) {
                sequence.setSequenceStorage(ToNativeStorageNode.executeUncached(sequence.getSequenceStorage(), sequence instanceof PBytesLike));
            } else if (!tupleCheckNode.isTupleOrList(inliningTarget, object)) {
                throw PRaiseNode.raiseStatic(inliningTarget, PythonBuiltinClassType.TypeError, ErrorMessages.BAD_ARG_TO_INTERNAL_FUNC);
            }
            return object;
        }
    }

    @Builtin(name = "storage_to_native_primitive", minNumOfPositionalArgs = 1)
    @GenerateNodeFactory
    abstract static class StorageToNativePrimitive extends PythonUnaryBuiltinNode {

        @TruffleBoundary
        @Specialization
        static Object doGeneric(Object object,
                        @Bind Node inliningTarget,
                        @Cached PyTupleCheckNode tupleCheckNode) {
            CApiContext.ensureCapiWasLoaded("internal API");
            if (object instanceof PArray array) {
                array.setSequenceStorage(ToNativePrimitiveStorageNode.executeUncached(array.getSequenceStorage()));
            } else if (object instanceof PSequence sequence) {
                sequence.setSequenceStorage(ToNativePrimitiveStorageNode.executeUncached(sequence.getSequenceStorage()));
            } else if (!tupleCheckNode.isTupleOrList(inliningTarget, object)) {
                throw PRaiseNode.raiseStatic(inliningTarget, PythonBuiltinClassType.TypeError, ErrorMessages.BAD_ARG_TO_INTERNAL_FUNC);
            }
            return object;
        }
    }

    @Builtin(name = J_EXTEND, minNumOfPositionalArgs = 1, doc = "Extends Java class and return HostAdapterCLass")
    @GenerateNodeFactory
    public abstract static class JavaExtendNode extends PythonUnaryBuiltinNode {
        @Specialization
        static Object doIt(Object value,
                        @Bind Node inliningTarget,
                        @CachedLibrary(limit = "3") InteropLibrary lib,
                        @Cached PRaiseNode raiseNode) {
            if (getContext(inliningTarget).getEnv().isPreInitialization()) {
                CompilerDirectives.transferToInterpreterAndInvalidate();
                throw new UnsupportedOperationException(ErrorMessages.CANT_EXTEND_JAVA_CLASS_NOT_JVM.toJavaStringUncached());
            }
            if (TruffleOptions.AOT) {
                CompilerDirectives.transferToInterpreterAndInvalidate();
                throw raiseNode.raise(inliningTarget, SystemError, ErrorMessages.CANT_EXTEND_JAVA_CLASS_NOT_JVM);
            }

            if (!isType(value, lib)) {
                throw raiseNode.raise(inliningTarget, TypeError, ErrorMessages.CANT_EXTEND_JAVA_CLASS_NOT_TYPE, value);
            }

            try {
                return PythonContext.get(inliningTarget).getEnv().createHostAdapter(new Object[]{value});
            } catch (Exception ex) {
                throw raiseNode.raise(inliningTarget, TypeError, PythonUtils.getMessage(ex), ex);
            }
        }

        protected static boolean isType(Object obj, InteropLibrary lib) {
            return lib.isHostObject(obj) && lib.isMetaObject(obj);
        }

    }

    @Builtin(name = "dis", minNumOfPositionalArgs = 1, parameterNames = {"obj", "quickened"}, doc = "Helper to disassemble code objects")
    @ArgumentClinic(name = "quickened", conversion = ArgumentClinic.ClinicConversion.Boolean, defaultValue = "false")
    @GenerateNodeFactory
    abstract static class DisNode extends PythonBinaryClinicBuiltinNode {
        @Specialization
        Object doMethod(PMethod method, boolean quickened) {
            final Object function = method.getFunction();
            if (function instanceof PFunction) {
                return doFunction((PFunction) function, quickened);
            }
            return PNone.NONE;
        }

        @Specialization
        Object doFunction(PFunction function, boolean quickened) {
            return doCode(function.getCode(), quickened);
        }

        @Specialization
        @TruffleBoundary
        Object doCode(PCode code, boolean quickened) {
            return toTruffleStringUncached(code.toDisassembledString(quickened));
        }

        @Fallback
        @SuppressWarnings("unused")
        Object doObject(Object value, Object quickened) {
            return PNone.NONE;
        }

        @Override
        protected ArgumentClinicProvider getArgumentClinic() {
            return GraalPythonModuleBuiltinsClinicProviders.DisNodeClinicProviderGen.INSTANCE;
        }
    }

    @Builtin(name = "super", minNumOfPositionalArgs = 1, doc = "Returns HostAdapter instance of the object or None")
    @GenerateNodeFactory
    public abstract static class JavaSuperNode extends PythonUnaryBuiltinNode {
        @Specialization
        @TruffleBoundary
        Object doIt(Object value) {
            try {
                return InteropLibrary.getUncached().readMember(value, "super");
            } catch (UnsupportedMessageException | UnknownIdentifierException e) {
                return PNone.NONE;
            }
        }
    }

    @Builtin(name = "which", minNumOfPositionalArgs = 1)
    @GenerateNodeFactory
    abstract static class WhichNode extends PythonUnaryBuiltinNode {

        private static String whichCallTarget(RootCallTarget callTarget) {
            RootNode rootNode = callTarget.getRootNode();
            String rootStr;
            if (rootNode instanceof BuiltinFunctionRootNode builtinFunctionRootNode) {
                rootStr = String.format("nodeClass=%s", builtinFunctionRootNode.getFactory().getNodeClass().getName());
            } else {
                rootStr = String.format("root=%s", rootNode.getClass().getName());
            }
            return rootStr;
        }

        @Specialization
        @TruffleBoundary
        // This is a builtin for debugging, so it also includes things that should never end up in
        // python value space
        static Object which(Object object) {
            if (object == null) {
                return "null";
            }
            String name = object.getClass().getName();
            Object detail = null;
            try {
                if (object instanceof PNone) {
                    detail = "NO_VALUE";
                } else if (object instanceof PBuiltinFunction fn) {
                    detail = whichCallTarget(fn.getCallTarget());
                } else if (object instanceof PBuiltinMethod fn) {
                    detail = whichCallTarget(fn.getBuiltinFunction().getCallTarget());
                } else if (object instanceof PSequence sequence) {
                    detail = sequence.getSequenceStorage();
                } else if (object instanceof PArray array) {
                    detail = array.getSequenceStorage();
                } else if (object instanceof PythonAbstractNativeObject nativeObject) {
                    detail = PythonUtils.formatPointer(nativeObject.getPtr());
                }
            } catch (Throwable t) {
                detail = "Detail computation threw exception: " + t;
            }
            String which = detail != null ? String.format("%s(%s)", name, detail) : name;
            return toTruffleStringUncached(which);
        }
    }

    @Builtin(name = "dump_heap", minNumOfPositionalArgs = 0)
    @GenerateNodeFactory
    abstract static class DumpHeapNode extends PythonBuiltinNode {
        @Specialization
        TruffleString doit(VirtualFrame frame,
                        @Bind Node inliningTarget,
                        @Cached TruffleString.FromJavaStringNode fromJavaStringNode,
                        @Cached PConstructAndRaiseNode.Lazy constructAndRaiseNode) {
            TruffleFile tempFile;
            try {
                PythonContext context = getContext();
                tempFile = context.getEnv().createTempFile(context.getEnv().getCurrentWorkingDirectory(), J_GRAALPYTHON_ID, ".hprof");
                tempFile.delete();
            } catch (IOException e) {
                throw constructAndRaiseNode.get(inliningTarget).raiseOSError(frame, e);
            }
            PythonUtils.dumpHeap(tempFile.getPath());
            return fromJavaStringNode.execute(tempFile.getPath(), TS_ENCODING);
        }
    }

    @Builtin(name = "java_assert", minNumOfPositionalArgs = 0, parameterNames = {"detailed"})
    @ArgumentClinic(name = "detailed", conversion = ArgumentClinic.ClinicConversion.Boolean, defaultValue = "false")
    @GenerateNodeFactory
    abstract static class JavaAssertNode extends PythonUnaryClinicBuiltinNode {
        @Override
        protected ArgumentClinicProvider getArgumentClinic() {
            return GraalPythonModuleBuiltinsClinicProviders.JavaAssertNodeClinicProviderGen.INSTANCE;
        }

        @SuppressWarnings("all")
        @Specialization
        boolean doit(boolean detailed) {
            if (detailed) {
                return PythonOptions.detailedAssertionsEnabled();
            }
            boolean assertOn = false;
            assert assertOn = true;
            return assertOn;
        }
    }

    @Builtin(name = "is_native_object", minNumOfPositionalArgs = 1)
    @GenerateNodeFactory
    abstract static class IsNativeObject extends PythonUnaryBuiltinNode {
        @Specialization
        boolean isNative(@SuppressWarnings("unused") PythonAbstractNativeObject obj) {
            return true;
        }

        @Fallback
        boolean isNative(@SuppressWarnings("unused") Object obj) {
            return false;
        }

    }

    @Builtin(name = "get_handle_table_id", minNumOfPositionalArgs = 1)
    @GenerateNodeFactory
    abstract static class GetHandleTableID extends PythonUnaryBuiltinNode {
        @Specialization
        @TruffleBoundary
        static Object doManaged(Object object) {
            if (ImageInfo.inImageCode()) {
                if (object instanceof PythonObject pythonObject) {
                    assert HandlePointerConverter.pointsToPyHandleSpace(pythonObject.getNativePointer());
                    PythonContext context = PythonContext.get(null);
                    assert GraalPyVarObject.fromTaggedPointer(context.getCApiContext(), pythonObject.getNativePointer()) != null;
                    return pythonObject.getNativePointer();
                }
                return NativeMemory.NULLPTR;
            }
            if (object instanceof PythonAbstractNativeObject) {
                return -1;
            }
            if (object instanceof PythonObject pythonObject) {
                long untagged = HandlePointerConverter.pointerToStub(pythonObject.getNativePointer());
                return CStructAccess.readIntField(untagged, CFields.GraalPyObject__handle_table_index__i);
            }
            return -1;
        }
    }

    @Builtin(name = "is_strong_handle_table_ref", minNumOfPositionalArgs = 1)
    @GenerateNodeFactory
    abstract static class IsWeakHandleTableRef extends PythonUnaryBuiltinNode {
        @Specialization
        @TruffleBoundary
        static boolean doGeneric(Object arg,
                        @Bind Node node) {
            PythonContext context = PythonContext.get(null);
            if (ImageInfo.inImageCode()) {
                if (!(arg instanceof Long l)) {
                    throw PRaiseNode.raiseStatic(node, PythonBuiltinClassType.TypeError);
                }

                GraalPyVarObject graalPyVarObject = GraalPyVarObject.fromTaggedPointer(context.getCApiContext(), l);
                Object managedObject = graalPyVarObject.wrapper;
                if (managedObject instanceof PythonObjectReference pythonObjectReference) {
                    return pythonObjectReference.isStrongReference();
                }
                return managedObject != null;
            }
            if (!(arg instanceof Integer id)) {
                throw PRaiseNode.raiseStatic(node, PythonBuiltinClassType.TypeError);
            }
            CApiNativeStub ref = CApiTransitions.nativeStubLookupGet(context.handleContext, 0, id);
            return ref instanceof PythonAbstractObject || ref instanceof PythonObjectReference pythonObjectReference && pythonObjectReference.isStrongReference();
        }
    }

    @Builtin(name = "has_id_reference", minNumOfPositionalArgs = 1)
    @GenerateNodeFactory
    abstract static class HasIdReference extends PythonUnaryBuiltinNode {
        @Specialization
        @TruffleBoundary
        static boolean doGeneric(Object object) {
            return object instanceof PythonAbstractNativeObject nativeObject && nativeObject.ref != null;
        }
    }

    @Builtin(name = "get_graalvm_version", minNumOfPositionalArgs = 0)
    @GenerateNodeFactory
    abstract static class GetGraalVmVersion extends PythonBuiltinNode {
        private static final TruffleString VERSION_STRING;
        static {
            String version = String.format("%d.%d.%d", GRAALVM_MAJOR, GRAALVM_MINOR, GRAALVM_MICRO);
            if (RELEASE_LEVEL != RELEASE_LEVEL_FINAL) {
                version += "-dev";
            }
            VERSION_STRING = TruffleString.fromJavaStringUncached(version, TS_ENCODING);
        }

        @Specialization
        TruffleString get() {
            return VERSION_STRING;
        }
    }

    @Builtin(name = "get_jdk_version", minNumOfPositionalArgs = 0)
    @GenerateNodeFactory
    abstract static class GetJdkVersion extends PythonBuiltinNode {
        @TruffleBoundary
        @Specialization
        TruffleString get() {
            return TruffleString.fromJavaStringUncached(System.getProperty("java.version"), TS_ENCODING);
        }
    }

    @Builtin(name = "get_max_process_count", minNumOfPositionalArgs = 0)
    @GenerateNodeFactory
    abstract static class GetMaxProcessCount extends PythonBuiltinNode {

        @TruffleBoundary
        @Specialization
        int get() {
            int numCpu = Runtime.getRuntime().availableProcessors();
            if (numCpu < 2) {
                return 1;
            }
            // Try a heuristic based on total memory
            int processCount;
            try {
                // Don't think of parsing /proc/meminfo, it doesn't account for cgroups
                Class<?> beanClass = Class.forName("com.sun.management.OperatingSystemMXBean");
                Method method = beanClass.getDeclaredMethod("getTotalMemorySize");
                long totalMemory = (long) method.invoke(ManagementFactory.getOperatingSystemMXBean());
                // Let's say we don't want to use more than 50% of total memory
                long usableMemory = totalMemory / 2;
                // Conservative estimate of how much memory GraalPy might use when loading many
                // heavy modules
                long memoryPerProcess = 3L * 1024 * 1024 * 1024;
                processCount = (int) (usableMemory / memoryPerProcess) - 1;
            } catch (Exception e) {
                // Do a coarse guess
                processCount = numCpu / 5;
            }
            return Math.min(numCpu, Math.max(1, processCount));
        }
    }

    @Builtin(name = "get_python_home_paths", minNumOfPositionalArgs = 0)
    @GenerateNodeFactory
    abstract static class GetPythonHomePaths extends PythonBuiltinNode {
        @TruffleBoundary
        @Specialization
        TruffleString get() {
            PythonContext context = getContext();
            TruffleString sep = TruffleString.fromJavaStringUncached(context.getEnv().getPathSeparator(), TS_ENCODING);
            return context.getStdlibHome().concatUncached(sep, TS_ENCODING, false).concatUncached(context.getCoreHome(), TS_ENCODING, false);
        }
    }

    @Builtin(name = "clear_interop_type_registry", maxNumOfPositionalArgs = 0)
    @GenerateNodeFactory
    public abstract static class ClearInteropTypeRegistry extends PythonBuiltinNode {

        @Specialization
        @TruffleBoundary
        Object doClear() {
            getContext().interopTypeRegistry.clear();
            PolyglotModuleBuiltins.clearInteropTypeRegistryCache(getContext());
            return PNone.NONE;
        }
    }

    @Builtin(name = "get_current_rss", maxNumOfPositionalArgs = 0)
    @GenerateNodeFactory
    public abstract static class GetCurrentRSS extends PythonBuiltinNode {

        @Specialization
        @TruffleBoundary
        Object currentRSS() {
            return getContext().getCApiContext().getCurrentRSS();
        }
    }

    @Builtin(name = "replicate_extensions_in_venv", minNumOfPositionalArgs = 2)
    @GenerateNodeFactory
    public abstract static class ReplicateExtNode extends PythonBuiltinNode {
        @Specialization
        @TruffleBoundary
        static Object replicate(TruffleString venvPath, int count,
                        @Bind Node node,
                        @Bind PythonContext context) {
            try {
                NativeLibraryLocator.replicate(context.getEnv().getPublicTruffleFile(venvPath.toJavaStringUncached()), context, count);
            } catch (NativeLibraryToolException e) {
                throw PRaiseNode.raiseStatic(node, PythonBuiltinClassType.ValueError, e);
            }
            return PNone.NONE;
        }
    }

    @Builtin(name = "foreign_number_list", maxNumOfPositionalArgs = 1)
    @GenerateNodeFactory
    public abstract static class ForeignNumberListNode extends PythonBuiltinNode {

        @Specialization
        @TruffleBoundary
        Object foreignNumberList(Object number) {
            return new ForeignNumberList(number);
        }

        @SuppressWarnings("static-method")
        @ExportLibrary(value = InteropLibrary.class, delegateTo = "number")
        static final class ForeignNumberList implements TruffleObject {
            final Object number;

            ForeignNumberList(Object number) {
                this.number = number;
            }

            @ExportMessage
            boolean hasArrayElements() {
                return true;
            }

            @ExportMessage
            boolean isArrayElementReadable(long index) {
                return index == 0;
            }

            @TruffleBoundary
            @ExportMessage
            Object readArrayElement(long index) throws InvalidArrayIndexException {
                if (!isArrayElementReadable(index)) {
                    throw InvalidArrayIndexException.create(index);
                }
                return number;
            }

            @ExportMessage
            long getArraySize() {
                return 1;
            }
        }
    }

    @Builtin(name = "foreign_wrapper", maxNumOfPositionalArgs = 1)
    @GenerateNodeFactory
    public abstract static class ForeignWrapperNode extends PythonBuiltinNode {

        @Specialization
        @TruffleBoundary
        Object foreignWrapper(Object object) {
            return new ForeignWrapper(object);
        }

        @SuppressWarnings({"unused", "static-method"})
        @ExportLibrary(value = InteropLibrary.class, delegateTo = "object")
        static final class ForeignWrapper implements TruffleObject {
            final Object object;

            ForeignWrapper(Object object) {
                this.object = object;
            }

            /*
             * Hide members as we want to treat the object solely by using its interop traits &
             * trait-specific messages and not unintentionally read or invoke one of its members
             * (methods or fields).
             */

            @ExportMessage
            boolean hasMembers() {
                return false;
            }

            @ExportMessage
            boolean isMemberReadable(String member) {
                return false;
            }

            @ExportMessage
            boolean isMemberModifiable(String member) {
                return false;
            }

            @ExportMessage
            boolean isMemberInsertable(String member) {
                return false;
            }

            @ExportMessage
            boolean isMemberRemovable(String member) {
                return false;
            }

            @ExportMessage
            boolean isMemberInvocable(String member) {
                return false;
            }

            @ExportMessage
            Object getMembers(boolean includeInternal) throws UnsupportedMessageException {
                throw UnsupportedMessageException.create();
            }

            @ExportMessage
            Object readMember(String member) throws UnsupportedMessageException {
                throw UnsupportedMessageException.create();
            }

            @ExportMessage
            void writeMember(String member, Object value) throws UnsupportedMessageException {
                throw UnsupportedMessageException.create();
            }

            @ExportMessage
            void removeMember(String member) throws UnsupportedMessageException {
                throw UnsupportedMessageException.create();
            }

            @ExportMessage
            Object invokeMember(String member, Object[] arguments) throws UnsupportedMessageException {
                throw UnsupportedMessageException.create();
            }
        }
    }

    @Builtin(name = "create_arrow_py_capsule", minNumOfPositionalArgs = 2)
    @GenerateNodeFactory
    public abstract static class CreateArrowPyCapsule extends PythonBinaryBuiltinNode {

        @Specialization
        static PTuple doCreate(long arrowArrayAddr, long arrowSchemaAddr,
                        @Bind Node inliningTarget,
                        @Cached PythonCextCapsuleBuiltins.PyCapsuleNewNode pyCapsuleNewNode) {
            PythonContext ctx = getContext(inliningTarget);
            long arrayDestructor = ctx.arrowSupport.getArrowArrayDestructor();
            long arrayCapsuleNamePointer = ctx.stringToNativeUtf8Bytes(ArrowArray.CAPSULE_NAME, true);
            PyCapsule arrowArrayCapsule = pyCapsuleNewNode.execute(inliningTarget, arrowArrayAddr, arrayCapsuleNamePointer, arrayDestructor);

            long schemaDestructor = ctx.arrowSupport.getArrowSchemaDestructor();
            long schemaCapsuleNamePointer = ctx.stringToNativeUtf8Bytes(ArrowSchema.CAPSULE_NAME, true);
            PyCapsule arrowSchemaCapsule = pyCapsuleNewNode.execute(inliningTarget, arrowSchemaAddr, schemaCapsuleNamePointer, schemaDestructor);
            return PFactory.createTuple(ctx.getLanguage(inliningTarget), new Object[]{arrowSchemaCapsule, arrowArrayCapsule});
        }
    }

    @Builtin(name = "load_file", minNumOfPositionalArgs = 1)
    @GenerateNodeFactory
    public abstract static class LoadFile extends PythonUnaryBuiltinNode {
        @TruffleBoundary
        @Specialization
        static PNone doit(TruffleString name,
                        @Bind PythonContext context) {
            context.getCore().loadFile(name, context.getCoreHomeOrFail());
            return PNone.NONE;
        }
    }
}
