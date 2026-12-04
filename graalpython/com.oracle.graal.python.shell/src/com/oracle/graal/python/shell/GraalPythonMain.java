/*
 * Copyright (c) 2017, 2026, Oracle and/or its affiliates.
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
package com.oracle.graal.python.shell;

import java.io.BufferedReader;
import java.io.EOFException;
import java.io.File;
import java.io.FileDescriptor;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.lang.management.ManagementFactory;
import java.nio.ByteBuffer;
import java.nio.CharBuffer;
import java.nio.charset.Charset;
import java.nio.charset.CharsetDecoder;
import java.nio.charset.CoderResult;
import java.nio.charset.CodingErrorAction;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Predicate;

import org.graalvm.launcher.AbstractLanguageLauncher;
import org.graalvm.nativeimage.ImageInfo;
import org.graalvm.nativeimage.ProcessProperties;
import org.graalvm.options.OptionCategory;
import org.graalvm.polyglot.Context;
import org.graalvm.polyglot.Context.Builder;
import org.graalvm.polyglot.Engine;
import org.graalvm.polyglot.PolyglotException;
import org.graalvm.polyglot.Source;
import org.graalvm.polyglot.Value;
import org.graalvm.shadowed.org.jline.reader.UserInterruptException;

public final class GraalPythonMain extends AbstractLanguageLauncher {

    private static final boolean IS_WINDOWS = System.getProperty("os.name") != null && System.getProperty("os.name").toLowerCase().contains("windows");

    private static final String SHORT_HELP = "usage: python [option] ... [-c cmd | -m mod | file | -] [arg] ...\n" +
                    "Try `python -h' for more information.";

    private static final String STRING_LIST_DELIMITER = "🏆";

    // Duplicate of SysModuleBuiltins.INT_MAX_STR_DIGITS_THRESHOLD
    private static final int INT_MAX_STR_DIGITS_THRESHOLD = 640;

    /**
     * The first method called with the arguments by the thin launcher is
     * {@link #preprocessArguments}.
     */
    public static void main(String[] args) {
        new GraalPythonMain().launch(args);
    }

    @Override
    protected String decodeArgument(byte[] argument) {
        Charset charset = Charset.defaultCharset();
        String decoded = new String(argument, charset);
        if (decoded.indexOf('\uFFFD') < 0) {
            return decoded;
        }
        return decodeArgument(argument, charset);
    }

    /*
     * Match documented Unix sys.argv behavior:
     * https://docs.python.org/3.12/library/sys.html#sys.argv
     * "When you need original bytes, you can get it by `[os.fsencode(arg) for arg in sys.argv]`."
     */
    private static String decodeArgument(byte[] argument, Charset charset) {
        CharsetDecoder decoder = charset.newDecoder().onMalformedInput(CodingErrorAction.REPORT).onUnmappableCharacter(CodingErrorAction.REPORT);
        StringBuilder builder = new StringBuilder(argument.length);
        ByteBuffer in = ByteBuffer.wrap(argument);
        CharBuffer out = CharBuffer.allocate(Math.max(1, (int) Math.ceil(argument.length * decoder.maxCharsPerByte())));
        while (true) {
            CoderResult result = decoder.decode(in, out, true);
            appendDecodedChars(builder, out);
            if (result.isUnderflow()) {
                break;
            } else if (result.isOverflow()) {
                continue;
            } else if (result.isError()) {
                int errorLength = result.length();
                for (int i = 0; i < errorLength && in.hasRemaining(); i++) {
                    builder.append((char) (0xDC00 + (in.get() & 0xff)));
                }
            }
        }
        while (true) {
            CoderResult result = decoder.flush(out);
            appendDecodedChars(builder, out);
            if (result.isUnderflow()) {
                break;
            }
        }
        return builder.toString();
    }

    private static void appendDecodedChars(StringBuilder builder, CharBuffer out) {
        out.flip();
        builder.append(out);
        out.clear();
    }

    private static final String LANGUAGE_ID = "python";

    private static final String J_PYENVCFG = "pyvenv.cfg";

    private static long startupWallClockTime = -1;
    private static long startupNanoTime = -1;

    private boolean verboseLauncher = false;
    private ArrayList<String> programArgs = null;
    private ArrayList<String> origArgs = null;
    private String commandString = null;
    private String inputFile = null;
    private boolean isolateFlag = false;
    private boolean ignoreEnv = false;
    private boolean safePath = false;
    private boolean inspectFlag = false;
    private boolean verboseFlag = false;
    private boolean quietFlag = false;
    private int optimizationLevel = 0;
    private boolean noUserSite = false;
    private boolean noSite = false;
    private boolean unbufferedIO = false;
    private boolean legacyWindowsStdio = false;
    private boolean multiContext = false;
    private int repeatedRuns = 1;
    private boolean snaptshotStartup = false;
    private boolean warnDefaultEncoding = false;
    private final List<String> xOptions = new ArrayList<>();
    private int intMaxStrDigits = -1;
    private int cpuCount = -1;
    private boolean cpuCountXOptionSet = false;
    private boolean cpuCountSet = false;
    private VersionAction versionAction = VersionAction.None;
    private List<String> givenArguments;
    private List<String> relaunchArgs;
    private boolean wantsExperimental = false;
    private Map<String, String> enginePolyglotOptions;
    private boolean dontWriteBytecode = false;
    private String warnOptions = null;
    private String checkHashPycsMode = "default";
    private String execName;

    public GraalPythonMain() {
        verboseLauncher = Boolean.parseBoolean(System.getenv("VERBOSE_GRAALVM_LAUNCHERS"));
    }

    protected static void setStartupTime() {
        if (GraalPythonMain.startupNanoTime == -1) {
            GraalPythonMain.startupNanoTime = System.nanoTime();
        }
        if (GraalPythonMain.startupWallClockTime == -1) {
            GraalPythonMain.startupWallClockTime = System.currentTimeMillis();
        }
    }

    private void polyglotGet(String exe, List<String> originalArgs) {
        List<String> args = new ArrayList<>();
        if (originalArgs.size() == 1 && !originalArgs.get(0).startsWith("-")) {
            args.add("-a");
        }
        args.addAll(originalArgs);
        if (!originalArgs.contains("-o")) {
            var binPath = Paths.get(exe).getParent();
            if (binPath != null) {
                args.add("-o");
                args.add(binPath.resolveSibling("modules").toString());
            }
        }
        if (!originalArgs.contains("-v")) {
            try (var tmpEngine = Engine.newBuilder().useSystemProperties(false).//
                            out(OutputStream.nullOutputStream()).//
                            err(OutputStream.nullOutputStream()).//
                            option("engine.WarnInterpreterOnly", "false").//
                            build()) {
                args.add("-v");
                args.add(tmpEngine.getVersion());
            }
        }
        try {
            org.graalvm.maven.downloader.Main.main(args.toArray(new String[0]));
        } catch (Exception e) {
            throw abort(e);
        }
        System.exit(0);
    }

    @Override
    protected List<String> preprocessArguments(List<String> givenArgs, Map<String, String> polyglotOptions) {
        String launcherName = getLauncherExecName();
        if (launcherName != null && (launcherName.endsWith("graalpy-polyglot-get") || launcherName.endsWith("graalpy-polyglot-get.exe"))) {
            polyglotGet(launcherName, givenArgs);
        }
        if (launcherName != null && (launcherName.endsWith("graalpy-config") || launcherName.endsWith("graalpy-config.exe"))) {
            givenArgs.addAll(0, List.of("-m", "graalpy-config"));
        }
        ArrayList<String> unrecognized = new ArrayList<>();
        List<String> envVmArgs = getDefaultEnvironmentArgs("GRAAL_PYTHON_VM_ARGS");
        List<String> envArgs = getDefaultEnvironmentArgs("GRAAL_PYTHON_ARGS");
        ArrayList<String> inputArgs = new ArrayList<>(envVmArgs);
        inputArgs.addAll(givenArgs);
        inputArgs.addAll(envArgs);
        givenArguments = new ArrayList<>(inputArgs);
        List<String> arguments = new ArrayList<>(inputArgs);
        List<String> subprocessArgs = new ArrayList<>();
        programArgs = new ArrayList<>();
        origArgs = new ArrayList<>();
        boolean posixBackendSpecified = false;
        boolean sha3BackendSpecified = false;
        boolean compressionBackendSpecified = false;
        boolean pyExpatBackendSpecified = false;
        boolean installSignalHandlersSpecified = false;
        boolean isolateNativeModulesSpecified = false;
        boolean jitModePresetSpecified = false;
        for (Iterator<String> argumentIterator = arguments.iterator(); argumentIterator.hasNext();) {
            String arg = argumentIterator.next();
            origArgs.add(arg);
            if (arg.startsWith("-")) {
                if (arg.length() == 1) {
                    // Lone dash should just be skipped
                    continue;
                }
                /*
                 * Our internal options with single-dash `-long-option` format should be tried first
                 * to resolve ambiguity with short options taking arguments
                 */
                if (wantsExperimental) {
                    switch (arg) {
                        case "-debug-java":
                            if (!isAOT()) {
                                subprocessArgs.add("agentlib:jdwp=transport=dt_socket,server=y,address=8000,suspend=y");
                                inputArgs.remove("-debug-java");
                            }
                            continue;
                        case "-debug-subprocess-java-port":
                        case "-debug-subprocess-java":
                            int subprocessDebuggerPort = 8000;
                            if (arg.equals("-debug-subprocess-java-port")) {
                                subprocessDebuggerPort = Integer.parseInt(argumentIterator.next());
                            }
                            addRelaunchArg("-debug-subprocess-java-port");
                            addRelaunchArg(Integer.toString(subprocessDebuggerPort + 1));
                            addRelaunchArg("--vm.agentlib:jdwp=transport=dt_socket,server=y,address=" + subprocessDebuggerPort + ",suspend=y");
                            continue;
                        case "-debug-perf":
                            unrecognized.add("--engine.TraceCompilation");
                            unrecognized.add("--engine.TraceCompilationDetails");
                            unrecognized.add("--engine.TraceInlining");
                            unrecognized.add("--engine.TraceSplitting");
                            unrecognized.add("--engine.TraceCompilationPolymorphism");
                            unrecognized.add("--engine.TraceAssumptions");
                            unrecognized.add("--engine.TraceTransferToInterpreter");
                            unrecognized.add("--engine.TracePerformanceWarnings=all");
                            unrecognized.add("--engine.CompilationFailureAction=Print");
                            inputArgs.remove("-debug-perf");
                            continue;
                        case "-multi-context":
                            multiContext = true;
                            continue;
                        case "-repeated-run":
                            repeatedRuns = 2;
                            continue;
                        case "-dump":
                            subprocessArgs.add("Dgraal.Dump=");
                            inputArgs.add("--engine.BackgroundCompilation=false");
                            inputArgs.remove("-dump");
                            continue;
                        case "-snapshot-startup":
                            snaptshotStartup = true;
                            continue;
                    }
                }
                if (arg.startsWith("--")) {
                    // Long options
                    switch (arg) {
                        // --help gets passed through as unrecognized
                        case "--version":
                            versionAction = VersionAction.PrintAndExit;
                            continue;
                        case "--show-version":
                            versionAction = VersionAction.PrintAndContinue;
                            continue;
                        case "--experimental-options":
                        case "--experimental-options=true":
                            /*
                             * This is the default Truffle experimental option flag. We also use it
                             * for our custom launcher options
                             */
                            wantsExperimental = true;
                            addRelaunchArg(arg);
                            unrecognized.add(arg);
                            continue;
                        case "--check-hash-based-pycs":
                            if (!argumentIterator.hasNext()) {
                                throw abort("Argument expected for the --check-hash-based-pycs option\n" + SHORT_HELP, 2);
                            }
                            checkHashPycsMode = argumentIterator.next();
                            continue;
                        default:
                            if (arg.startsWith("--llvm.") ||
                                            matchesPythonOption(arg, "CoreHome") ||
                                            matchesPythonOption(arg, "StdLibHome") ||
                                            matchesPythonOption(arg, "CAPI") ||
                                            matchesPythonOption(arg, "PosixModuleBackend") ||
                                            matchesPythonOption(arg, "Sha3ModuleBackend") ||
                                            matchesPythonOption(arg, "CompressionModulesBackend") ||
                                            matchesPythonOption(arg, "PyExpatModuleBackend") ||
                                            matchesPythonOption(arg, "UnicodeCharacterDatabaseNativeFallback")) {
                                addRelaunchArg(arg);
                            }
                            if (matchesPythonOption(arg, "PosixModuleBackend")) {
                                posixBackendSpecified = true;
                            }
                            if (matchesPythonOption(arg, "Sha3ModuleBackend")) {
                                sha3BackendSpecified = true;
                            }
                            if (matchesPythonOption(arg, "CompressionModulesBackend")) {
                                compressionBackendSpecified = true;
                            }
                            if (matchesPythonOption(arg, "PyExpatModuleBackend")) {
                                pyExpatBackendSpecified = true;
                            }
                            if (matchesPythonOption(arg, "InstallSignalHandlers")) {
                                installSignalHandlersSpecified = true;
                            }
                            if (matchesPythonOption(arg, "IsolateNativeModules")) {
                                isolateNativeModulesSpecified = true;
                            }
                            // possibly a polyglot argument
                            unrecognized.add(arg);
                            continue;
                    }
                }
                // Short options
                /*
                 * Multiple options can be clustered together (`-vE`). They can also be repeated
                 * (`-OO`). And some of them can take a parameter that may be in the next argument
                 * (`-m some_module`) or follow immediately (`-msome_module`).
                 */
                String remainder = arg.substring(1);
                shortOptionLoop: while (!remainder.isEmpty()) {
                    char option = remainder.charAt(0);
                    remainder = remainder.substring(1);
                    switch (option) {
                        case 'b':
                            // TODO implement
                            /*
                             * Issue warnings about str(bytes_instance), str(bytearray_instance) and
                             * comparing bytes/bytearray with str. (-bb: issue errors)
                             */
                            break;
                        case 'B':
                            dontWriteBytecode = true;
                            break;
                        case 'c':
                            programArgs.add("-c");
                            commandString = getShortOptionParameter(argumentIterator, remainder, 'c');
                            break shortOptionLoop;
                        case 'd':
                            // TODO implement
                            /* Turn on parser debugging output */
                            break;
                        case 'E':
                            ignoreEnv = true;
                            break;
                        case '?':
                        case 'h':
                            unrecognized.add("--help");
                            break;
                        case 'i':
                            inspectFlag = true;
                            break;
                        case 'I':
                            noUserSite = true;
                            ignoreEnv = true;
                            isolateFlag = true;
                            safePath = true;
                            break;
                        case 'P':
                            safePath = true;
                            break;
                        case 'm':
                            programArgs.add("-m");
                            String module = getShortOptionParameter(argumentIterator, remainder, 'm');
                            commandString = "import runpy; runpy._run_module_as_main('" + module + "')";
                            break shortOptionLoop;
                        case 'O':
                            optimizationLevel++;
                            break;
                        case 'R':
                            // TODO implement
                            break;
                        case 'q':
                            quietFlag = true;
                            break;
                        case 's':
                            noUserSite = true;
                            break;
                        case 'S':
                            noSite = true;
                            break;
                        case 't':
                            // Ignored even in CPython, for backwards compatibility
                            break;
                        case 'W':
                            if (warnOptions == null) {
                                warnOptions = "";
                            } else {
                                warnOptions += ",";
                            }
                            warnOptions += getShortOptionParameter(argumentIterator, remainder, 'W');
                            break shortOptionLoop;
                        case 'u':
                            unbufferedIO = true;
                            break;
                        case 'v':
                            verboseFlag = true;
                            break;
                        case 'V':
                            versionAction = VersionAction.PrintAndExit;
                            break;
                        case 'X':
                            // CPython ignores unknown/unsupported -X options, so we can do that too
                            String xOption = getShortOptionParameter(argumentIterator, remainder, 'X');
                            xOptions.add(xOption);
                            if ("warn_default_encoding".equals(xOption)) {
                                warnDefaultEncoding = true;
                            } else if (xOption.startsWith("int_max_str_digits")) {
                                int eq = xOption.indexOf('=');
                                if (eq > 0) {
                                    intMaxStrDigits = validateIntMaxStrDigits(xOption.substring(eq), "-X int_max_str_digits");
                                }
                            } else if (xOption.equals("cpu_count") || xOption.startsWith("cpu_count=")) {
                                cpuCount = validateCpuCount(xOption, true);
                                cpuCountXOptionSet = true;
                                cpuCountSet = true;
                            } else if ("jit".equals(xOption) || xOption.startsWith("jit=")) {
                                applyJitModePreset(polyglotOptions, xOption);
                                jitModePresetSpecified = true;
                            }
                            break shortOptionLoop;
                        default:
                            throw abort(String.format("Unknown option -%c\n", option) + SHORT_HELP, 2);
                    }
                }
            } else {
                // Not an option, has to be a file name
                inputFile = arg;
                programArgs.add(arg);
            }

            if (inputFile != null || commandString != null) {
                while (argumentIterator.hasNext()) {
                    String a = argumentIterator.next();
                    programArgs.add(a);
                    origArgs.add(a);
                }
                break;
            }
        }

        if (!isAOT()) {
            for (String arg : ManagementFactory.getRuntimeMXBean().getInputArguments()) {
                if (arg.equals("-ea")) {
                    addRelaunchArg("--vm.ea");
                    break;
                }
            }
        }
        if (Boolean.getBoolean("truffle.DetailedAssertions")) {
            addRelaunchArg("--vm.Dtruffle.DetailedAssertions=true");
        }

        // According to CPython if no arguments are given, they contain an empty string.
        if (programArgs.isEmpty()) {
            programArgs.add("");
        }

        if (!subprocessArgs.isEmpty()) {
            subExec(inputArgs, subprocessArgs);
        }
        if (!posixBackendSpecified) {
            polyglotOptions.put("python.PosixModuleBackend", "native");
        }
        if (!sha3BackendSpecified) {
            polyglotOptions.put("python.Sha3ModuleBackend", "native");
        }
        if (!compressionBackendSpecified) {
            polyglotOptions.put("python.CompressionModulesBackend", "native");
        }
        if (!pyExpatBackendSpecified) {
            polyglotOptions.put("python.PyExpatModuleBackend", "native");
        }
        if (!installSignalHandlersSpecified) {
            polyglotOptions.put("python.InstallSignalHandlers", "true");
        }
        if (!isolateNativeModulesSpecified) {
            polyglotOptions.put("python.IsolateNativeModules", "false");
        }
        if (!jitModePresetSpecified) {
            applyJitModePreset(polyglotOptions, "jit=1");
        }
        // Never emit warnings that mess up the output
        unrecognized.add("--engine.WarnInterpreterOnly=false");
        return unrecognized;
    }

    private String getShortOptionParameter(Iterator<String> argumentIterator, String remainder, char option) {
        String ret;
        if (remainder.isEmpty()) {
            if (!argumentIterator.hasNext()) {
                throw abort(String.format("Argument expected for the -%c option\n", option) + SHORT_HELP, 2);
            }
            ret = argumentIterator.next();
        } else {
            ret = remainder;
        }
        origArgs.add(ret);
        return ret;
    }

    @Override
    protected AbortException abortUnrecognizedArgument(String argument) {
        throw abort(String.format("Unknown option %s\n", argument) + SHORT_HELP, 2);
    }

    @Override
    protected void validateArguments(Map<String, String> polyglotOptions) {
        if (multiContext) {
            // Hack to pass polyglot options to the shared engine, not to the context which would
            // refuse them
            this.enginePolyglotOptions = new HashMap<>(polyglotOptions);
            polyglotOptions.clear();
        }
    }

    private void addRelaunchArg(String arg) {
        if (relaunchArgs == null) {
            relaunchArgs = new ArrayList<>();
        }
        relaunchArgs.add(arg);
    }

    private String[] execListWithRelaunchArgs(String executableName) {
        if (relaunchArgs == null) {
            return new String[]{executableName};
        } else {
            ArrayList<String> execList = new ArrayList<>(relaunchArgs.size() + 1);
            execList.add(executableName);
            execList.addAll(relaunchArgs);
            return execList.toArray(new String[execList.size()]);
        }
    }

    private static void print(String string) {
        System.err.println(string);
    }

    private String getLauncherExecName() {
        if (execName != null) {
            return execName;
        }
        execName = getProgramName();
        log("initial executable name: ", execName);
        if (execName == null) {
            return null;
        }
        execName = calculateProgramFullPath(execName, Files::isExecutable, null);
        log("resolved executable name: ", execName);
        return execName;
    }

    /**
     * Follows the same semantics as CPython's {@code getpath.c:calculate_program_full_path} to
     * determine the full program path if we just got a non-absolute program name. This method
     * handles the following cases:
     * <dl>
     * <dt><b>Program name is an absolute path</b></dt>
     * <dd>Just return {@code program}.</dd>
     * <dt><b>Program name is a relative path</b></dt>
     * <dd>it will resolve it to an absolute path. E.g. {@code "./python3"} will become {@code
     * "<current_working_dir>/python3"}/dd>
     * <dt><b>Program name is neither an absolute nor a relative path</b></dt>
     * <dd>It will resolve the program name wrt. to the {@code PATH} env variable. Since it may be
     * that the {@code PATH} variable is not available, this method will return {@code null}</dd>
     * </dl>
     *
     * @param program The program name as passed in the process' argument vector (position 0).
     * @param isExecutable Check whether given {@link Path} exists and is executable (for testing).
     * @param envPath If non-null: value to be used as $PATH (for testing), otherwise
     *            {@link #getEnv(String)} is used to retrieve $PATH.
     * @return The absolute path to the program or {@code null}.
     */
    private String calculateProgramFullPath(String program, Predicate<Path> isExecutable, String envPath) {
        Path programPath;
        try {
            programPath = Paths.get(program);
        } catch (InvalidPathException e) {
            return null;
        }

        // If this is an absolute path, we are already fine.
        if (programPath.isAbsolute()) {
            if (IS_WINDOWS) {
                String resolvedProgramNameWithExtension = getProgramNameWithExtension(isExecutable, program);
                if (resolvedProgramNameWithExtension != null) {
                    return resolvedProgramNameWithExtension;
                }
            }
            return program;
        }

        /*
         * If there is no slash in the arg[0] path, then we have to assume python is on the user's
         * $PATH, since there's no other way to find a directory to start the search from. If $PATH
         * isn't exported, you lose.
         */
        if (programPath.getNameCount() < 2) {
            // Resolve the program name with respect to the PATH variable.
            String path = envPath != null ? envPath : getEnv("PATH");
            if (path != null) {
                log("resolving the executable name in $PATH = ", path);
                int i, previous = 0;
                do {
                    i = path.indexOf(File.pathSeparatorChar, previous);
                    int end = i == -1 ? path.length() : i;
                    Path resolvedProgramName = Paths.get(path.substring(previous, end)).resolve(programPath);
                    if (isExecutable.test(resolvedProgramName)) {
                        return resolvedProgramName.toString();
                    }

                    // On windows, the program name may be without the extension
                    if (IS_WINDOWS) {
                        String resolvedProgramNameWithExtension = getProgramNameWithExtension(isExecutable, resolvedProgramName.toString());
                        if (resolvedProgramNameWithExtension != null) {
                            return resolvedProgramNameWithExtension;
                        }
                    }

                    // next start is the char after the separator because we have "path0:path1" and
                    // 'i' points to ':'
                    previous = i + 1;
                } while (i != -1);
            } else {
                log("executable name looks like it is from $PATH, but $PATH is not available.");
            }
            return null;
        }
        // It's seemingly a relative path, so we can just resolve it to an absolute one.
        assert !programPath.isAbsolute();
        /*
         * Another special case (see: CPython function "getpath.c:copy_absolute"): If the program
         * name starts with "./" (on Unix; or similar on other systems) then the path is
         * canonicalized.
         */
        if (".".equals(programPath.getName(0).toString())) {
            return programPath.toAbsolutePath().normalize().toString();
        }
        return programPath.toAbsolutePath().toString();
    }

    private static String getProgramNameWithExtension(Predicate<Path> isExecutable, String programStr) {
        if (isExecutable.test(Path.of(programStr))) {
            return programStr;
        }
        if (programStr.length() <= 3 || programStr.charAt(programStr.length() - 4) != '.') {
            // program has no file extension
            Path programNameWithExtension = null;
            String pathExtEnvvar = getEnv("PATHEXT");
            if (pathExtEnvvar != null) {
                // default extensions are defined
                String[] pathExts = pathExtEnvvar.toLowerCase().split(";");
                for (String pathExt : pathExts) {
                    programNameWithExtension = Path.of(programStr + pathExt);
                    if (isExecutable.test(programNameWithExtension)) {
                        return programNameWithExtension.toString();
                    }
                }
            }
        }
        return null;
    }

    private String[] getExecutableList() {
        String launcherExecName = getLauncherExecName();
        if (launcherExecName != null) {
            return execListWithRelaunchArgs(launcherExecName);
        }

        // This should only be reached if this main is directly executed via Java.
        if (!isAOT()) {
            StringBuilder sb = new StringBuilder();
            ArrayList<String> exec_list = new ArrayList<>();
            sb.append(System.getProperty("java.home")).append(File.separator).append("bin").append(File.separator).append("java");
            exec_list.add(sb.toString());
            String javaOptions = getEnv("_JAVA_OPTIONS");
            String javaToolOptions = getEnv("JAVA_TOOL_OPTIONS");
            for (String arg : ManagementFactory.getRuntimeMXBean().getInputArguments()) {
                if (arg.matches("(-Xrunjdwp:|-agentlib:jdwp=).*suspend=y.*")) {
                    arg = arg.replace("suspend=y", "suspend=n");
                } else if (arg.matches(".*ThreadPriorityPolicy.*")) {
                    // skip this one, it may cause warnings
                    continue;
                } else if ((javaOptions != null && javaOptions.contains(arg)) || (javaToolOptions != null && javaToolOptions.contains(arg))) {
                    // both _JAVA_OPTIONS and JAVA_TOOL_OPTIONS are added during
                    // JVM startup automatically. We do not want to repeat these
                    // for subprocesses, because they should also pick up those
                    // variables.
                    continue;
                }
                exec_list.add(arg);
            }
            exec_list.add("-classpath");
            exec_list.add(System.getProperty("java.class.path"));
            exec_list.add(getMainClass());
            if (relaunchArgs != null) {
                exec_list.addAll(relaunchArgs);
            }
            return exec_list.toArray(new String[exec_list.size()]);
        }

        return new String[]{""};
    }

    private String getExecutable() {
        if (ImageInfo.inImageBuildtimeCode()) {
            return "";
        } else {
            String launcherExecName = getLauncherExecName();
            if (launcherExecName != null) {
                return launcherExecName;
            }
            log("cannot determine the executable path. Using java command invocation for executable.");
            String[] executableList = getExecutableList();
            for (int i = 0; i < executableList.length; i++) {
                if (executableList[i].matches("\\s")) {
                    executableList[i] = "'" + executableList[i].replace("'", "\\'") + "'";
                }
            }
            return String.join(" ", executableList);
        }
    }

    @Override
    protected void launch(Builder contextBuilder) {
        GraalPythonMain.setStartupTime();
        String cachePrefix = null;

        // prevent the use of System.out/err - they are PrintStreams which suppresses exceptions
        contextBuilder.out(new FileOutputStream(FileDescriptor.out));
        contextBuilder.err(new FileOutputStream(FileDescriptor.err));
        if (!ignoreEnv) {
            String pythonpath = getEnv("PYTHONPATH");
            if (pythonpath != null) {
                contextBuilder.option("python.PythonPath", pythonpath);
            }
            String optimize = getEnv("PYTHONOPTIMIZE");
            if (optimize != null) {
                int level = 1;
                try {
                    int value = Integer.parseInt(optimize.stripLeading());
                    if (value >= 0) {
                        level = value;
                    }
                } catch (NumberFormatException e) {
                    // CPython treats non-empty invalid values as level 1.
                }
                optimizationLevel = Math.max(optimizationLevel, level);
            }
            inspectFlag = inspectFlag || getBoolEnv("PYTHONINSPECT");
            noUserSite = noUserSite || getBoolEnv("PYTHONNOUSERSITE");
            safePath = safePath || getBoolEnv("PYTHONSAFEPATH");
            verboseFlag = verboseFlag || getBoolEnv("PYTHONVERBOSE");
            unbufferedIO = unbufferedIO || getBoolEnv("PYTHONUNBUFFERED");
            legacyWindowsStdio = getBoolEnv("PYTHONLEGACYWINDOWSSTDIO");
            dontWriteBytecode = dontWriteBytecode || getBoolEnv("PYTHONDONTWRITEBYTECODE");
            String maxStrDigitsEnv = getEnv("PYTHONINTMAXSTRDIGITS");
            if (intMaxStrDigits < 0 && maxStrDigitsEnv != null) {
                intMaxStrDigits = validateIntMaxStrDigits(maxStrDigitsEnv, "PYTHONINTMAXSTRDIGITS");
            }
            String cpuCountEnv = getEnv("PYTHON_CPU_COUNT");
            if (!cpuCountXOptionSet && cpuCountEnv != null) {
                cpuCount = validateCpuCount(cpuCountEnv, false);
                cpuCountSet = true;
            }

            String hashSeed = getEnv("PYTHONHASHSEED");
            if (hashSeed != null) {
                contextBuilder.option("python.HashSeed", hashSeed);
            }

            String envWarnOptions = getEnv("PYTHONWARNINGS");
            if (envWarnOptions != null && !envWarnOptions.isEmpty()) {
                if (warnOptions == null) {
                    warnOptions = envWarnOptions;
                } else {
                    warnOptions = envWarnOptions + "," + warnOptions;
                }
            }
            cachePrefix = getEnv("PYTHONPYCACHEPREFIX");

            String encoding = getEnv("PYTHONIOENCODING");
            if (encoding != null) {
                contextBuilder.option("python.StandardStreamEncoding", encoding);
            }
        }
        if (warnOptions == null || warnOptions.isEmpty()) {
            warnOptions = "";
        }
        String executable = getContextOptionIfSetViaCommandLine("Executable");
        if (executable != null) {
            contextBuilder.option("python.ExecutableList", toAbsolutePath(executable));
        } else {
            executable = getExecutable();
            contextBuilder.option("python.Executable", toAbsolutePath(executable));
            // The unlikely separator is used because options need to be
            // strings. See PythonOptions.getExecutableList()
            String[] executableList = getExecutableList();
            executableList[0] = toAbsolutePath(executableList[0]);
            contextBuilder.option("python.ExecutableList", String.join(STRING_LIST_DELIMITER, executableList));
            // We try locating and loading options from pyvenv.cfg according to PEP405 as long as
            // the user did not explicitly pass some options that would be otherwise loaded from
            // pyvenv.cfg. Notable usage of this feature is GraalPython venvs which generate a
            // launcher script that passes those options explicitly without relying on pyvenv.cfg
            boolean tryVenvCfg = !hasContextOptionSetViaCommandLine("PythonHome") &&
                            getEnv("GRAAL_PYTHONHOME") == null;
            if (tryVenvCfg) {
                findAndApplyVenvCfg(contextBuilder, executable);
            }
        }

        origArgs.add(0, toAbsolutePath(executable));
        contextBuilder.option("python.OrigArgv", String.join(STRING_LIST_DELIMITER, origArgs));
        StringBuilder serializedXOptions = new StringBuilder();
        for (String xOption : xOptions) {
            serializedXOptions.append(xOption.length()).append(':').append(xOption);
        }
        contextBuilder.option("python.XOptions", serializedXOptions.toString());

        // setting this to make sure our TopLevelExceptionHandler calls the excepthook
        // to print Python exceptions
        contextBuilder.option("python.AlwaysRunExcepthook", "true");
        if (optimizationLevel > 0) {
            contextBuilder.option("python.OptimizationLevel", Integer.toString(optimizationLevel));
        }
        contextBuilder.option("python.InspectFlag", Boolean.toString(inspectFlag));
        contextBuilder.option("python.VerboseFlag", Boolean.toString(verboseFlag));
        contextBuilder.option("python.IsolateFlag", Boolean.toString(isolateFlag));
        contextBuilder.option("python.SafePathFlag", Boolean.toString(safePath));
        contextBuilder.option("python.WarnOptions", warnOptions);
        contextBuilder.option("python.WarnDefaultEncodingFlag", Boolean.toString(warnDefaultEncoding));
        if (intMaxStrDigits > 0) {
            contextBuilder.option("python.IntMaxStrDigits", Integer.toString(intMaxStrDigits));
        }
        if (cpuCountSet) {
            contextBuilder.option("python.CpuCount", Integer.toString(cpuCount));
        }
        contextBuilder.option("python.DontWriteBytecodeFlag", Boolean.toString(dontWriteBytecode));
        contextBuilder.option("python.QuietFlag", Boolean.toString(quietFlag));
        contextBuilder.option("python.NoUserSiteFlag", Boolean.toString(noUserSite));
        contextBuilder.option("python.NoSiteFlag", Boolean.toString(noSite));
        if (!noSite) {
            contextBuilder.option("python.ForceImportSite", "true");
        }
        contextBuilder.option("python.IgnoreEnvironmentFlag", Boolean.toString(ignoreEnv));
        contextBuilder.option("python.UnbufferedIO", Boolean.toString(unbufferedIO));
        if (IS_WINDOWS) {
            contextBuilder.option("python.LegacyWindowsStdio", Boolean.toString(legacyWindowsStdio));
        }

        ConsoleHandler consoleHandler = createConsoleHandler(System.in, System.out);
        contextBuilder.arguments(getLanguageId(), programArgs.toArray(new String[programArgs.size()]));
        contextBuilder.in(consoleHandler.createInputStream());
        boolean tty = isTTY();
        contextBuilder.option("python.TerminalIsInteractive", Boolean.toString(tty));

        contextBuilder.option("python.CheckHashPycsMode", checkHashPycsMode);
        contextBuilder.option("python.RunViaLauncher", "true");
        if (inputFile != null) {
            contextBuilder.option("python.InputFilePath", inputFile);
        }

        contextBuilder.option("python.DontWriteBytecodeFlag", Boolean.toString(dontWriteBytecode));
        if (cachePrefix != null) {
            contextBuilder.option("python.PyCachePrefix", cachePrefix);
        }

        setOptionIfNotSetViaCommandLine(contextBuilder, "AllowSignalHandlers", "true");

        setOptionIfNotSetViaCommandLine(contextBuilder, "WarnExperimentalFeatures", "false");
        setOptionIfNotSetViaCommandLine(contextBuilder, "UnicodeCharacterDatabaseNativeFallback", "true");

        if (multiContext) {
            contextBuilder.engine(Engine.newBuilder().allowExperimentalOptions(true).options(enginePolyglotOptions).build());
        }

        int rc = 1;
        for (int i = 0; i < repeatedRuns; i++) {
            try (Context context = contextBuilder.build()) {
                runVersionAction(versionAction, context.getEngine());

                if (snaptshotStartup) {
                    evalInternal(context, "__graalpython__.startup_wall_clock_ts = " + startupWallClockTime + "; __graalpython__.startup_nano = " + startupNanoTime);
                }

                Value sysModule = evalInternal(context, "import sys; sys");
                if (!quietFlag && (verboseFlag || (commandString == null && inputFile == null && tty))) {
                    print("Python " + sysModule.getMember("version").asString() + " on " + sysModule.getMember("platform"));
                    if (!noSite) {
                        print("Type \"help\", \"copyright\", \"credits\" or \"license\" for more information.");
                    }
                }

                boolean basicReplRequested = !tty || (!ignoreEnv && getBoolEnv("PYTHON_BASIC_REPL"));
                sysModule.putMember("_console_handler", consoleHandler);
                if (basicReplRequested && tty && !isolateFlag && (inspectFlag || (commandString == null && inputFile == null))) {
                    evalInternal(context, "import readline, rlcompleter");
                }

                if (commandString != null || inputFile != null || !tty) {
                    try {
                        evalNonInteractive(context, consoleHandler);
                        rc = 0;
                    } catch (PolyglotException e) {
                        if (e.isExit()) {
                            rc = e.getExitStatus();
                        } else {
                            throw e;
                        }
                    } catch (NoSuchFileException e) {
                        printFileNotFoundException(e);
                    }
                }
                if ((tty && commandString == null && inputFile == null) || inspectFlag) {
                    boolean inspecting = commandString != null || inputFile != null;
                    inspectFlag = false;
                    evalInternal(context, "__graalpython__.run_interactive_hook()");
                    if (inspecting) {
                        // The inspected program may have changed os.environ since the launcher started.
                        basicReplRequested = !tty || (!ignoreEnv && evalInternal(context, "import os; bool(os.environ.get('PYTHON_BASIC_REPL'))").asBoolean());
                    }
                    if (!basicReplRequested && canUsePyRepl(context)) {
                        rc = readEvalPrintPyRepl(context, inspecting);
                    } else {
                        rc = readEvalPrint(context, consoleHandler, sysModule);
                    }
                }
            } catch (RuntimeException e) {
                if (e instanceof PolyglotException pe && pe.isExit()) {
                    rc = pe.getExitStatus();
                } else if (e.getMessage() != null && e.getMessage().contains("did not complete all polyglot threads")) {
                    // Python may end up with stuck threads and code would legitimately expect those to
                    // simply die with the process. In an embedding (or CPython subinterpreters) this
                    // is a problem, so Truffle throws an IllegalStateException when closing the
                    // context if that occurs. But here we have a launcher and usually we do not care
                    // about this problem during exit. For an example and some discussion, see
                    // https://discuss.python.org/t/getting-rid-of-daemon-threads/68836/14 where NJS
                    // brings up getaddrinfo which may just block in native for an arbitrary amount of
                    // time and prevent us from shutting down the thread.
                    if (!verboseFlag) {
                        System.exit(rc);
                    }
                } else {
                    throw e;
                }
            } catch (IOException e) {
                rc = 1;
                e.printStackTrace();
            }
            if (rc != 0) {
                System.exit(rc);
            }
        }
    }

    private static boolean getBoolEnv(String var) {
        return getEnv(var) != null;
    }

    private static String getEnv(String var) {
        String value = System.getenv(var);
        if (value == null || value.isEmpty()) {
            return null;
        }
        return value;
    }

    private int validateIntMaxStrDigits(String input, String name) {
        try {
            int value = Integer.parseInt(input);
            if (value == 0 || value >= INT_MAX_STR_DIGITS_THRESHOLD) {
                return value;
            }
        } catch (NumberFormatException e) {
            // fallthrough
        }
        throw abort(String.format("%s: invalid limit; must be >= %d  or 0 for unlimited.", name, INT_MAX_STR_DIGITS_THRESHOLD), 1);
    }

    private int validateCpuCount(String input, boolean xOption) {
        String value = input;
        if (xOption) {
            int eq = input.indexOf('=');
            if (eq < 0) {
                throw abort("-X cpu_count=n option: n is missing or an invalid number, n must be greater than 0", 1);
            }
            value = input.substring(eq + 1);
        }
        if (value.equals("default")) {
            return -1;
        }
        try {
            int count = Integer.parseInt(value.stripLeading());
            if (count > 0) {
                return count;
            }
        } catch (NumberFormatException e) {
            // fallthrough
        }
        throw abort("-X cpu_count=n option: n is missing or an invalid number, n must be greater than 0", 1);
    }

    private void applyJitModePreset(Map<String, String> polyglotOptions, String xOption) {
        boolean fallbackRuntime = usesFallbackRuntime();
        switch (xOption) {
            case "jit=0":
                if (!fallbackRuntime) {
                    polyglotOptions.put("engine.Compilation", "false");
                }
                break;
            case "jit=1":
                if (!fallbackRuntime) {
                    applyLatencyJitPreset(polyglotOptions);
                }
                break;
            case "jit=2":
                if (!fallbackRuntime) {
                    applyThroughputJitPreset(polyglotOptions);
                }
                break;
            default:
                throw abort("Invalid argument for the -X jit option: expected jit=0, jit=1, or jit=2\n" + SHORT_HELP, 2);
        }
    }

    private boolean usesFallbackRuntime() {
        return findOptionDescriptor("engine", "engine.Compilation") == null;
    }

    private static void applyLatencyJitPreset(Map<String, String> polyglotOptions) {
        polyglotOptions.put("engine.CompilerThreads", "1");
        applyRaisedJitThresholds(polyglotOptions);
    }

    private static void applyThroughputJitPreset(Map<String, String> polyglotOptions) {
        polyglotOptions.put("engine.Mode", "throughput");
        applyRaisedJitThresholds(polyglotOptions);
    }

    private static void applyRaisedJitThresholds(Map<String, String> polyglotOptions) {
        polyglotOptions.put("engine.FirstTierCompilationThreshold", "2000");
        polyglotOptions.put("engine.LastTierCompilationThreshold", "50000");
        polyglotOptions.put("engine.OSRCompilationThreshold", "200704");
        polyglotOptions.put("engine.SingleTierCompilationThreshold", "10000");
    }

    private static String toAbsolutePath(String executable) {
        if (executable.isEmpty()) {
            return executable;
        }
        if (executable.contains(":")) {
            // this is either already an absolute windows path, or not a single executable
            return executable;
        }
        return Paths.get(executable).toAbsolutePath().toString();
    }

    // Rough equivalent of CPython's pyvenv.cfg logic in Modules/getpath.py
    private void findAndApplyVenvCfg(Builder contextBuilder, String executable) {
        Path executablePath;
        try {
            executablePath = Paths.get(executable);
        } catch (InvalidPathException e) {
            log("cannot determine path of the executable");
            return;
        }
        Path binDir = executablePath.getParent();
        if (binDir == null) {
            log("parent directory of the executable does not exist");
            return;
        }
        Path venvCfg = binDir.resolve(J_PYENVCFG);
        log("checking: ", venvCfg);
        if (!Files.exists(venvCfg)) {
            Path binParent = binDir.getParent();
            if (binParent == null) {
                return;
            }
            venvCfg = binParent.resolve(J_PYENVCFG);
            log("checking: ", venvCfg);
            if (!Files.exists(venvCfg)) {
                return;
            }
        }
        log("found: ", venvCfg);
        try (BufferedReader reader = Files.newBufferedReader(venvCfg)) {
            String line;
            while ((line = reader.readLine()) != null) {
                String[] parts = line.split("=", 2);
                if (parts.length != 2) {
                    continue;
                }
                String name = parts[0].trim();
                switch (name) {
                    case "home":
                        try {
                            Path homeProperty = Paths.get(parts[1].trim());
                            Path graalpyHome = homeProperty;
                            /*
                             * (tfel): According to PEP 405, the home key is the directory of the
                             * Python executable from which this virtual environment was created,
                             * that is, it usually ends with "/bin" on a Unix system. On Windows,
                             * the base Python should be in the top-level directory or under
                             * "\Scripts". To support running from Maven artifacts where we don't
                             * have a working executable, we patched our shipped venv module to set
                             * the home path without a "/bin" or "\\Scripts" suffix, so we
                             * explicitly check for those two subfolder cases and otherwise assume
                             * the home key is directly pointing to the Python home.
                             */
                            if (graalpyHome.endsWith("bin") || graalpyHome.endsWith("Scripts")) {
                                graalpyHome = graalpyHome.getParent();
                            }
                            contextBuilder.option("python.PythonHome", graalpyHome.toString());
                            /*
                             * First try to resolve symlinked executables, since that may be more
                             * accurate than assuming the executable in 'home'.
                             */
                            Path baseExecutable = null;
                            try {
                                Path realPath = executablePath.toRealPath();
                                if (!realPath.equals(executablePath.toAbsolutePath())) {
                                    baseExecutable = realPath;
                                }
                            } catch (IOException ex) {
                                // Ignore
                            }
                            if (baseExecutable == null) {
                                baseExecutable = homeProperty.resolve(executablePath.getFileName());
                            }
                            if (Files.exists(baseExecutable)) {
                                contextBuilder.option("python.BaseExecutable", baseExecutable.toString());
                                if ("/app".equals(baseExecutable.toString())) {
                                    // GraalOS case
                                    contextBuilder.option("python.PythonHome", "/");
                                } else {
                                    /*
                                     * This is needed to support the legacy GraalVM layout where the
                                     * executable is a symlink into the 'languages' directory.
                                     */
                                    contextBuilder.option("python.PythonHome", baseExecutable.getParent().getParent().toString());
                                }
                            }
                        } catch (NullPointerException | InvalidPathException ex) {
                            // NullPointerException covers the possible null result of getParent()
                            warn("Could not set PYTHONHOME according to the pyvenv.cfg file.");
                        }
                        break;
                    case "venvlauncher_command":
                        setOptionIfNotSetViaCommandLine(contextBuilder, "VenvlauncherCommand", parts[1].trim());
                        break;
                    case "base-prefix":
                        setOptionIfNotSetViaCommandLine(contextBuilder, "SysBasePrefix", parts[1].trim());
                        break;
                    case "base-executable":
                        setOptionIfNotSetViaCommandLine(contextBuilder, "BaseExecutable", parts[1].trim());
                        break;
                }
            }
        } catch (IOException ex) {
            throw abort("Could not read the pyvenv.cfg file.", 66);
        }
    }

    private static boolean matchesPythonOption(String arg, String key) {
        assert !key.startsWith("python.");
        return arg.startsWith("--python." + key) || arg.startsWith("--" + key);
    }

    private String getContextOptionIfSetViaCommandLine(String key) {
        if (System.getProperty("polyglot.python." + key) != null) {
            return System.getProperty("polyglot.python." + key);
        }
        for (String f : givenArguments) {
            if (matchesPythonOption(f, key)) {
                String[] splits = f.split("=", 2);
                if (splits.length > 1) {
                    return splits[1];
                } else {
                    return "true";
                }
            }
        }
        return null;
    }

    private void setOptionIfNotSetViaCommandLine(Context.Builder builder, String key, String value) {
        if (!hasContextOptionSetViaCommandLine(key)) {
            builder.option("python." + key, value);
        }
    }

    private boolean hasContextOptionSetViaCommandLine(String key) {
        if (System.getProperty("polyglot.python." + key) != null) {
            return System.getProperty("polyglot.python." + key) != null;
        }
        for (String f : givenArguments) {
            if (matchesPythonOption(f, key)) {
                return true;
            }
        }
        return false;
    }

    private static void printFileNotFoundException(NoSuchFileException e) {
        String reason = e.getReason();
        if (reason == null) {
            reason = "No such file or directory";
        }
        System.err.println(GraalPythonMain.class.getCanonicalName() + ": can't open file '" + e.getFile() + "': " + reason);
    }

    private void evalNonInteractive(Context context, ConsoleHandler consoleHandler) throws IOException {
        Source src;
        if (commandString != null) {
            src = Source.newBuilder(getLanguageId(), commandString, "<string>").option("python.RegisterSource", "true").build();
        } else {
            // the path is passed through a context option, may be empty when running from stdin
            src = Source.newBuilder(getLanguageId(), "__graalpython__.run_path()", "<internal>").internal(true).option("python.NoPythonFrame", "true").build();
        }
        context.eval(src);
    }

    @Override
    protected String getLanguageId() {
        return LANGUAGE_ID;
    }

    @Override
    protected void printHelp(OptionCategory maxCategory) {
        System.out.println("usage: python [option] ... (-c cmd | file) [arg] ...\n" +
                        "Options and arguments (and corresponding environment variables):\n" +
                        "-B     : this disables writing .py[co] files on import\n" +
                        "-c cmd : program passed in as string (terminates option list)\n" +
                        // "-d : debug output from parser; also PYTHONDEBUG=x\n" +
                        "-E     : ignore PYTHON* environment variables (such as PYTHONPATH)\n" +
                        "-h     : print this help message and exit (also --help)\n" +
                        "-i     : inspect interactively after running script; forces a prompt even\n" +
                        "         if stdin does not appear to be a terminal; also PYTHONINSPECT=x\n" +
                        "-m mod : run library module as a script (terminates option list)\n" +
                        "-O     : remove assert statements from generated bytecode; also PYTHONOPTIMIZE=x\n" +
                        "-OO    : remove doc-strings in addition to the -O optimizations\n" +
                        "-P     : don't prepend a potentially unsafe path to sys.path; also PYTHONSAFEPATH" +
                        "-R     : on CPython, this enables the use of a pseudo-random salt to make\n" +
                        "         hash()values of various types be unpredictable between separate\n" +
                        "         invocations of the interpreter, as a defense against denial-of-service\n" +
                        "         attacks; GraalPython always enables this and the flag has no effect.\n" +
                        "-q     : don't print version and copyright messages on interactive startup\n" +
                        "-I     : don't add user site and script directory to sys.path; also PYTHONNOUSERSITE\n" +
                        "-s     : don't add user site directory to sys.path; also PYTHONNOUSERSITE\n" +
                        "-S     : don't imply 'import site' on initialization\n" +
                        "-u     : unbuffered binary stdout and stderr; also PYTHONUNBUFFERED=x\n" +
                        "-v     : verbose (trace import statements); also PYTHONVERBOSE=x\n" +
                        "         can be supplied multiple times to increase verbosity\n" +
                        "-V     : print the Python version number and exit (also --version)\n" +
                        "         when given twice, print more information about the build\n" +
                        "-X opt : set implementation-specific option\n" +
                        "         CPython-compatible options supported by GraalPy: warn_default_encoding, int_max_str_digits, cpu_count\n" +
                        "         GraalPy implementation-specific options: jit=0|1|2 (default: jit=1)\n" +
                        "-W arg : warning control; arg is action:message:category:module:lineno\n" +
                        "         also PYTHONWARNINGS=arg\n" +
                        "file   : program read from script file\n" +
                        "-      : program read from stdin\n" +
                        "arg ...: arguments passed to program in sys.argv[1:]\n" +
                        "\n" +
                        "Other environment variables:\n" +
                        "PYTHONSTARTUP: file executed on interactive startup (no default)\n" +
                        "PYTHONPATH   : ':'-separated list of directories prefixed to the\n" +
                        "               default module search path.  The result is sys.path.\n" +
                        "PYTHONHOME   : alternate <prefix> directory (or <prefix>:<exec_prefix>).\n" +
                        "               The default module search path uses <prefix>/pythonX.X.\n" +
                        "PYTHON_CPU_COUNT: override the return value of os.cpu_count() (-X cpu_count).\n" +
                        "PYTHONCASEOK : ignore case in 'import' statements (Windows).\n" +
                        "PYTHONIOENCODING: Encoding[:errors] used for stdin/stdout/stderr.\n" +
                        "PYTHONLEGACYWINDOWSSTDIO: use legacy Windows console I/O.\n" +
                        "PYTHONHASHSEED: if this variable is set to 'random', the effect is the same\n" +
                        "   as specifying the -R option: a random value is used to seed the hashes of\n" +
                        "   str, bytes and datetime objects.  It can also be set to an integer\n" +
                        "   in the range [0,4294967295] to get hash values with a predictable seed.\n" +
                        "PYTHONPYCACHEPREFIX: if this is set, GraalPython will write .pyc files in a mirror\n" +
                        "   directory tree at this path, instead of in __pycache__ directories within the source tree.\n" +
                        "GRAAL_PYTHON_ARGS: the value is added as arguments as if passed at the end of the\n" +
                        "   commandline. Arguments are split on whitespace - you can use \" and/or ' as required to\n" +
                        "   group them. Alternatively, if the value starts with a vertical tab character, the entire\n" +
                        "   value is split at vertical tabs and the elements are used as arguments without any further\n" +
                        "   escaping. If the value ends with a vertical tab, it is also purged from the environment\n" +
                        "   when the interpreter runs, so that GraalPy subprocess will not pick it up\n" +
                        "   There are two special substitutions for this variable: any `$$' in the value is replaced\n" +
                        "   with the current process id, and any $UUID$ is replaced with random unique string\n" +
                        "   that may contain letters, digits, and '-'. To pass a literal `$$', you must escape the\n" +
                        "   second `$' like so: `$\\$'\n" +
                        "GRAAL_PYTHON_VM_ARGS: the value is prepended as arguments as if passed at the beginning\n" +
                        "   of the commandline. See GRAAL_PYTHON_ARGS for details.\n" +
                        (wantsExperimental ? "\nArguments specific to the Graal Python launcher:\n" +
                                        "--show-version : print the Python version number and continue.\n" +
                                        "-CC            : run the C compiler used for generating GraalPython C extensions.\n" +
                                        "                 All following arguments are passed to the compiler.\n" +
                                        "-LD            : run the linker used for generating GraalPython C extensions.\n" +
                                        "                 All following arguments are passed to the linker.\n" +
                                        "\nEnvironment variables specific to the Graal Python launcher:\n" : ""));
    }

    @Override
    protected void collectArguments(Set<String> options) {
        // This list of arguments is used when we are launched through the Polyglot
        // launcher
        options.add("-c");
        options.add("-h");
        options.add("-V");
        options.add("--version");
        options.add("--show-version");
    }

    private static ConsoleHandler createConsoleHandler(InputStream inStream, OutputStream outStream) {
        if (!isTTY()) {
            return new DefaultConsoleHandler(inStream, IS_WINDOWS);
        } else {
            return new JLineConsoleHandler(inStream, outStream);
        }
    }

    private boolean canUsePyRepl(Context context) {
        try {
            return evalInternal(context, """
                            from _pyrepl.main import CAN_USE_PYREPL, FAIL_REASON
                            if not CAN_USE_PYREPL and FAIL_REASON:
                                import sys
                                from _pyrepl.trace import trace
                                trace(FAIL_REASON)
                                print(FAIL_REASON, file=sys.stderr)
                            CAN_USE_PYREPL""").asBoolean();
        } catch (PolyglotException e) {
            return false;
        }
    }

    private int readEvalPrintPyRepl(Context context, boolean inspecting) {
        String source;
        if (inspecting) {
            source = """
                            from _pyrepl.main import interactive_console
                            interactive_console()""";
        } else {
            source = """
                            import runpy
                            runpy._run_module_as_main('_pyrepl')""";
        }
        try {
            evalInternal(context, source);
            return 0;
        } catch (PolyglotException e) {
            if (e.isExit()) {
                return e.getExitStatus();
            }
            throw e;
        }
    }

    /**
     * The read-eval-print loop, which can take input from a console, command line expression or a
     * file. There are two ways the repl can terminate:
     * <ol>
     * <li>A {@code quit} command is executed successfully.</li>
     * <li>EOF on the input.</li>
     * </ol>
     * In case 2, we must implicitly execute a {@code quit("default, 0L, TRUE} command before
     * exiting. So,in either case, we never return.
     */
    private int readEvalPrint(Context context, ConsoleHandler consoleHandler, Value sysModule) {
        try {
            while (true) { // processing inputs
                boolean doEcho = doEcho(context);
                String ps1 = doEcho ? sysModule.getMember("ps1").asString() : null;

                try {
                    String input = consoleHandler.readLine(ps1);
                    if (input == null) {
                        throw new EOFException();
                    }
                    if (canSkipFromEval(input)) {
                        // nothing to parse
                        continue;
                    }

                    String ps2 = null;
                    StringBuilder sb = new StringBuilder(input).append('\n');
                    while (true) { // processing subsequent lines while input is incomplete
                        try {
                            context.eval(Source.newBuilder(getLanguageId(), sb.toString(), "<stdin>").interactive(true).option("python.RegisterSource", "true").buildLiteral());
                            flushInteractiveOutput(sysModule);
                        } catch (PolyglotException e) {
                            if (ps2 == null) {
                                ps2 = doEcho ? sysModule.getMember("ps2").asString() : null;
                            }
                            if (e.isIncompleteSource()) {
                                // read more input until we get an empty line
                                String additionalInput;
                                boolean isIncompleteCode = false; // this for cases like empty lines
                                                                  // in tripplecode, where the
                                                                  // additional input can be empty,
                                                                  // but we should still continue
                                do {
                                    additionalInput = consoleHandler.readLine(ps2);
                                    sb.append(additionalInput).append('\n');
                                    try {
                                        // We try to parse every time, when an additional input is
                                        // added to find out if there is continuation exception or
                                        // other error. If there is other error, we have to stop
                                        // to ask for additional input.
                                        context.parse(Source.newBuilder(getLanguageId(), sb.toString(), "<stdin>").interactive(true).option("python.RegisterSource", "true").buildLiteral());
                                        e = null;   // the parsing was ok -> try to eval
                                                    // the code in outer while loop
                                        isIncompleteCode = false;
                                    } catch (PolyglotException pe) {
                                        if (!pe.isIncompleteSource()) {
                                            e = pe;
                                            break;
                                        } else {
                                            isIncompleteCode = true;
                                        }
                                    }
                                } while (additionalInput != null && isIncompleteCode);
                                // Here we can be in these cases:
                                // The parsing of the code with additional code was ok
                                // The parsing of the code with additional code thrown an error,
                                // which is not IncompleteSourceException
                                if (additionalInput == null) {
                                    throw new EOFException();
                                }
                                if (e == null) {
                                    // the last source (with additional input) was parsed correctly,
                                    // so we can execute it.
                                    continue;
                                }
                            }
                            flushInteractiveOutput(sysModule);
                            // process the exception from eval or from the last parsing of the input
                            // + additional source
                            if (e.isExit()) {
                                // usually from quit
                                throw new ExitException(e.getExitStatus());
                            } else if (e.isInternalError()) {
                                /*
                                 * The stacktrace should have been printed above by
                                 * TopLevelExceptionHandler. We continue the repl even though the
                                 * system may be broken
                                 */
                                System.err.println("An internal error occurred, continue at your own risk");
                            }
                        }
                        break;
                    }
                } catch (EOFException e) {
                    if (!noSite) {
                        try {
                            context.eval(Source.newBuilder(getLanguageId(), "import site; exit()\n", "<internal>").internal(true).interactive(true).buildLiteral());
                        } catch (PolyglotException e2) {
                            if (e2.isExit()) {
                                // don't use the exit code from the PolyglotException
                                return 0;
                            } else if (e2.isCancelled()) {
                                continue;
                            }
                            throw new RuntimeException("error while calling exit", e);
                        }
                    }
                    System.out.println();
                    return 0;
                } catch (UserInterruptException e) {
                    // interrupted by ctrl-c
                }
            }
        } catch (ExitException e) {
            return e.code;
        }
    }

    private static void flushInteractiveOutput(Value sysModule) {
        flushInteractiveStream(sysModule, "stderr");
        flushInteractiveStream(sysModule, "stdout");
    }

    private static void flushInteractiveStream(Value sysModule, String name) {
        try {
            Value stream = sysModule.getMember(name);
            if (stream != null && !stream.isNull() && stream.canInvokeMember("flush")) {
                stream.invokeMember("flush");
            }
        } catch (PolyglotException | UnsupportedOperationException e) {
            // Match CPython's interactive flush_io: stream flush failures are ignored.
        }
    }

    private static boolean canSkipFromEval(String input) {
        String[] split = input.split("\n");
        for (String s : split) {
            if (!s.isEmpty() && !s.startsWith("#")) {
                return false;
            }
        }
        return true;
    }

    private Value evalInternal(Context context, String code) {
        return context.eval(Source.newBuilder(getLanguageId(), code, "<internal>").internal(true).option("python.NewGlobals", "true").option("python.NoPythonFrame", "true").buildLiteral());
    }

    /**
     * Some system properties have already been read at this point, so to change them, we just
     * re-execute the process with the additional options.
     */
    private void subExec(List<String> args, List<String> subProcessDefs) {
        List<String> cmd = getCmdline(args, subProcessDefs);
        try {
            System.exit(new ProcessBuilder(cmd.toArray(new String[0])).inheritIO().start().waitFor());
        } catch (IOException | InterruptedException e) {
            Thread.currentThread().interrupt();
            System.err.println(e.getMessage());
            System.exit(-1);
        }
    }

    protected String getResolvedExecutableName() {
        // Note that with thin launchers, graalpy is an actual executable
        // that loads and starts GraalPy from a shared library
        if (ImageInfo.inImageRuntimeCode()) {
            // This is the fastest, most straightforward way to get the name of the actual
            // executable, i.e., with symlinks resolved all the way down to graalpy
            String executableName = getNativeExecutableName();
            if (executableName != null) {
                return executableName;
            }
        }
        // The program name can be a symlink, or a command resolved via $PATH
        // We use getLauncherExecName, which should resolve $PATH commands for us
        String launcherExecName = getLauncherExecName();
        if (launcherExecName == null) {
            return null;
        }
        Path programPath = Paths.get(launcherExecName);
        Path realPath;
        try {
            // toRealPath resolves symlinks along the way
            realPath = programPath.toRealPath();
        } catch (IOException ex) {
            throw abort(String.format("Cannot determine the executable name from path: '%s'", programPath), 72);
        }
        Path f = realPath.getFileName();
        if (f == null) {
            throw abort(String.format("Cannot determine the executable name from path: '%s'", realPath), 73);
        }
        return f.toString();
    }

    private List<String> getCmdline(List<String> args, List<String> subProcessDefs) {
        List<String> cmd = new ArrayList<>();
        if (isAOT()) {
            cmd.add(getNativeExecutableName());
            for (String subProcArg : subProcessDefs) {
                assert subProcArg.startsWith("D");
                cmd.add("--native." + subProcArg);
            }
        } else {
            cmd.add(System.getProperty("java.home") + File.separator + "bin" + File.separator + "java");
            switch (System.getProperty("java.vm.name")) {
                case "Java HotSpot(TM) 64-Bit Server VM":
                    cmd.add("-server");
                    break;
                case "Java HotSpot(TM) 64-Bit Client VM":
                    cmd.add("-client");
                    break;
                default:
                    break;
            }
            cmd.addAll(ManagementFactory.getRuntimeMXBean().getInputArguments());
            cmd.add("-cp");
            cmd.add(ManagementFactory.getRuntimeMXBean().getClassPath());
            for (String subProcArg : subProcessDefs) {
                assert subProcArg.startsWith("D") || subProcArg.startsWith("agent");
                cmd.add("-" + subProcArg);
            }
            cmd.add(getMainClass());
        }

        cmd.addAll(args);
        return cmd;
    }

    private static String getNativeExecutableName() {
        String executableName = ProcessProperties.getExecutableName();
        if (executableName != null) {
            try {
                if (Files.isExecutable(Path.of(executableName))) {
                    return executableName;
                }
            } catch (InvalidPathException e) {
                // Try the process handle below.
            }
        }
        return ProcessHandle.current().info().command().orElse(executableName);
    }

    private static final class ExitException extends RuntimeException {
        private static final long serialVersionUID = 1L;
        private final int code;

        ExitException(int code) {
            this.code = code;
        }
    }

    private static enum State {
        NORMAL,
        SINGLE_QUOTE,
        DOUBLE_QUOTE,
        ESCAPE_SINGLE_QUOTE,
        ESCAPE_DOUBLE_QUOTE,
        VTAB_DELIMITED,
    }

    private static final int IDX_PID = 0;
    private static final int IDX_UUID = 1;

    private static List<String> getDefaultEnvironmentArgs(String envName) {
        String envArgsOpt = getEnv(envName);
        ArrayList<String> envArgs = new ArrayList<>();
        if (envArgsOpt != null) {
            String[] pidAndUUID = new String[2];
            State s = State.NORMAL;
            StringBuilder sb = new StringBuilder();
            char[] charArray = envArgsOpt.toCharArray();
            for (int i = 0; i < charArray.length; i++) {
                char x = charArray[i];
                if (i == 0 && x == '\013') {
                    s = State.VTAB_DELIMITED;
                } else if (s == State.VTAB_DELIMITED && x == '\013') {
                    if (sb.isEmpty()) {
                        envArgs.add("");
                    } else {
                        addArgument(pidAndUUID, envArgs, sb);
                    }
                } else if (s == State.VTAB_DELIMITED) {
                    assert x != '\013';
                    sb.append(x);
                } else if (s == State.NORMAL && Character.isWhitespace(x)) {
                    addArgument(pidAndUUID, envArgs, sb);
                } else {
                    if (x == '"') {
                        if (s == State.NORMAL) {
                            s = State.DOUBLE_QUOTE;
                        } else if (s == State.DOUBLE_QUOTE) {
                            s = State.NORMAL;
                        } else if (s == State.ESCAPE_DOUBLE_QUOTE) {
                            s = State.DOUBLE_QUOTE;
                            sb.append(x);
                        } else {
                            sb.append(x);
                        }
                    } else if (x == '\'') {
                        if (s == State.NORMAL) {
                            s = State.SINGLE_QUOTE;
                        } else if (s == State.SINGLE_QUOTE) {
                            s = State.NORMAL;
                        } else if (s == State.ESCAPE_SINGLE_QUOTE) {
                            s = State.SINGLE_QUOTE;
                            sb.append(x);
                        } else {
                            sb.append(x);
                        }
                    } else if (x == '\\') {
                        if (s == State.SINGLE_QUOTE) {
                            s = State.ESCAPE_SINGLE_QUOTE;
                        } else if (s == State.DOUBLE_QUOTE) {
                            s = State.ESCAPE_DOUBLE_QUOTE;
                        }
                    } else {
                        sb.append(x);
                    }
                }
            }
            addArgument(pidAndUUID, envArgs, sb);
        }
        return envArgs;
    }

    private static void addArgument(String[] pidAndUUID, ArrayList<String> envArgs, StringBuilder sb) {
        if (!sb.isEmpty()) {
            String string = sb.toString();
            if (sb.indexOf("$UUID$") != -1) {
                if (pidAndUUID[IDX_UUID] == null) {
                    pidAndUUID[IDX_UUID] = UUID.randomUUID().toString();
                }
                assert pidAndUUID[IDX_UUID] != null;
                string = string.replace("$UUID$", pidAndUUID[IDX_UUID]);
            }
            if (sb.indexOf("$$") != -1) {
                if (pidAndUUID[IDX_PID] == null) {
                    if (isAOT()) {
                        pidAndUUID[IDX_PID] = String.valueOf(ProcessProperties.getProcessID());
                    } else {
                        pidAndUUID[IDX_PID] = ManagementFactory.getRuntimeMXBean().getName().split("@")[0];
                    }
                }
                assert pidAndUUID[IDX_PID] != null;
                string = string.replace("$$", pidAndUUID[IDX_PID]);
            }
            String arg = string.replace("\\$", "$");
            envArgs.add(arg);
            sb.setLength(0);
        }
    }

    private static boolean doEcho(@SuppressWarnings("unused") Context context) {
        return true;
    }

    private void log(String message) {
        log(message, "");
    }

    private void log(String message1, Object message2) {
        if (verboseLauncher) {
            System.err.println("GraalPy launcher: " + message1 + message2);
        }
    }
}
