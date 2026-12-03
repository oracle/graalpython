/*
 * Copyright (c) 2023, 2026, Oracle and/or its affiliates. All rights reserved.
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
package com.oracle.graal.python.resources;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HexFormat;
import java.util.List;
import java.util.function.Predicate;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

import com.oracle.truffle.api.CompilerDirectives;
import com.oracle.truffle.api.InternalResource;

/**
 * This code needs to be kept in sync somehow with the suite.py code. In particular, the layouts
 * produced by the unpacking logic in {@link #unpackFiles} should produce the same layout as the
 * GRAALPYTHON_GRAALVM_SUPPORT distribution in the suite.py.
 */
@InternalResource.Id(value = "python-home", componentId = "python", optional = true)
public final class PythonResource implements InternalResource {
    private static final Path BASE_PATH = Path.of("META-INF", "resources");
    private static final String LIBGRAALPY = "libgraalpy";
    private static final String LIBPYTHON = "libpython";
    private static final String INCLUDE = "include";
    private static final String LIBGRAALPY_FILES = LIBGRAALPY + ".files";
    private static final String LIBPYTHON_FILES = LIBPYTHON + ".files";
    private static final String INCLUDE_FILES = "include.files";
    private static final String NI_FILES = "ni.files";
    private static final String NATIVE_FILES = "native.files";
    private static final Path LIBGRAALPY_SHA256 = Path.of(LIBGRAALPY + ".sha256");
    private static final Path LIBPYTHON_SHA256 = Path.of(LIBPYTHON + ".sha256");
    private static final Path INCLUDE_SHA256 = Path.of("include.sha256");
    private static final Path NI_SHA256 = Path.of("ni.sha256");
    private static final Path VERSIONS_SHA256 = Path.of("versions.sha256");
    private static final Path NATIVE_SHA256 = Path.of("native.sha256");

    private final String include = ResourcesFilter.getProperty(ResourcesFilter.INCLUDE_PROP);
    private final String exclude = ResourcesFilter.getProperty(ResourcesFilter.EXCLUDE_PROP);

    @Override
    public void unpackFiles(Env env, Path targetDirectory) throws IOException {
        OS os = env.getOS();
        CPUArchitecture cpuArchitecture = env.getCPUArchitecture();
        Path osArch = Path.of(PythonResourcePlatform.resourceDirectory(os, cpuArchitecture));
        GraalPyPlatformInfoProviderImpl.VersionsInfo versionsInfo = GraalPyPlatformInfoProviderImpl.getVersionsInfo();
        ResourcesFilter filter = new ResourcesFilter(include, exclude);
        if (os.equals(OS.WINDOWS)) {
            env.unpackResourceFiles(BASE_PATH.resolve(LIBPYTHON_FILES), targetDirectory.resolve("Lib"), BASE_PATH.resolve(LIBPYTHON), filter);
            env.unpackResourceFiles(BASE_PATH.resolve(LIBGRAALPY_FILES), targetDirectory.resolve("lib-graalpython"), BASE_PATH.resolve(LIBGRAALPY), filter);
            env.unpackResourceFiles(BASE_PATH.resolve(INCLUDE_FILES), targetDirectory.resolve("Include"), BASE_PATH.resolve(INCLUDE), filter);
        } else {
            String pythonMajMin = "python" + versionsInfo.pythonMajor() + "." + versionsInfo.pythonMinor();
            env.unpackResourceFiles(BASE_PATH.resolve(LIBPYTHON_FILES), targetDirectory.resolve("lib").resolve(pythonMajMin), BASE_PATH.resolve(LIBPYTHON), filter);
            env.unpackResourceFiles(BASE_PATH.resolve(LIBGRAALPY_FILES),
                            targetDirectory.resolve("lib").resolve("graalpy" + versionsInfo.graalVMajor() + "." + versionsInfo.graalVMinor()), BASE_PATH.resolve(LIBGRAALPY),
                            filter);
            env.unpackResourceFiles(BASE_PATH.resolve(INCLUDE_FILES), targetDirectory.resolve("include").resolve(pythonMajMin + versionsInfo.pythonAbiFlags()), BASE_PATH.resolve(INCLUDE), filter);
        }
        // ni files are in the same place on all platforms
        env.unpackResourceFiles(BASE_PATH.resolve(NI_FILES), targetDirectory, BASE_PATH, filter);
        // native files already have the correct structure
        if (!os.equals(OS.UNSUPPORTED) && !cpuArchitecture.equals(CPUArchitecture.UNSUPPORTED)) {
            env.unpackResourceFiles(BASE_PATH.resolve(osArch).resolve(NATIVE_FILES), targetDirectory, BASE_PATH.resolve(osArch), filter);
        } else {
            // Native resources are not available for unsupported operating systems.
            if (!filter.test(Path.of(NATIVE_FILES))) {
                throw new IOException("Extracting native resources failed for " +
                                osArch.toString() +
                                ". This means that GraalPy cannot use native extensions and some built-in features that rely on native code will be unavailable. " +
                                "Currently supported platforms are linux/amd64, linux/aarch64, macos/aarch64, and windows/amd64. " +
                                "If you are running on one of these platforms and are receiving this error, that indicates a bug in this build of GraalPy. " +
                                "If you are running on a different platform and want to keep going with this unsupported configuration, you can specify the system property \"" +
                                ResourcesFilter.EXCLUDE_PROP +
                                "\" with a pattern to exclude \"" +
                                NATIVE_FILES +
                                "\" to continue past this point. ");
            }
        }

        if (filter.log) {
            System.out.println("unpacked python resources:");
            System.out.println("include pattern: '" + filter.include + "'");
            System.out.println("exclude pattern: '" + filter.exclude + "'");
            listFiles("included files:", filter.included);
            listFiles("excluded files:", filter.excluded);
        }
    }

    private static void listFiles(String header, List<String> l) {
        if (!l.isEmpty()) {
            Collections.sort(l);
            System.out.println(header);
            for (String s : l) {
                System.out.println("\t" + s);
            }
        }
    }

    private static class ResourcesFilter implements Predicate<Path> {

        private final boolean log;
        private final Pattern includePattern;
        private final Pattern excludePattern;
        private final String exclude;
        private final String include;
        private final List<String> excluded;
        private final List<String> included;
        private static final String INCLUDE_PROP = "org.graalvm.python.resources.include";
        private static final String EXCLUDE_PROP = "org.graalvm.python.resources.exclude";
        private static final String LOG_PROP = "org.graalvm.python.resources.log";

        private ResourcesFilter(String include, String exclude) {
            this.include = include;
            this.exclude = exclude;
            log = Boolean.parseBoolean(getProperty(LOG_PROP));
            includePattern = include != null ? compile(include, INCLUDE_PROP) : null;
            excludePattern = exclude != null ? compile(exclude, EXCLUDE_PROP) : null;
            included = log ? new ArrayList<>() : null;
            excluded = log ? new ArrayList<>() : null;
        }

        private static Pattern compile(String re, String property) {
            try {
                return Pattern.compile(re);
            } catch (PatternSyntaxException pse) {
                throw new IllegalArgumentException("could not compile regex pattern '" + re + "' provided by system property '" + property + "'", pse);
            }
        }

        @Override
        public boolean test(Path path) {
            String absolutePath = path.toAbsolutePath().toString();
            if (File.separator.equals("\\")) {
                absolutePath = absolutePath.replaceAll("\\\\", "/");
            }
            if ((includePattern != null && !includePattern.matcher(absolutePath).matches()) ||
                            (excludePattern != null && excludePattern.matcher(absolutePath).matches())) {
                if (log) {
                    excluded.add(absolutePath);
                }
                return false;
            } else {
                if (log) {
                    included.add(absolutePath);
                }
                return true;
            }
        }

        private static String getProperty(String prop) {
            String s = System.getProperty(prop);
            if (s != null) {
                if (s.isEmpty()) {
                    s = null;
                } else if (s.startsWith("\"") && s.endsWith("\"")) {
                    // native-gradle-plugin sends system properties wrapped in "
                    s = s.substring(1, s.length() - 1);
                }
            }
            return s;
        }
    }

    @Override
    public String versionHash(Env env) {
        List<Path> hashFiles = List.of(LIBGRAALPY_SHA256, LIBPYTHON_SHA256, NI_SHA256, INCLUDE_SHA256);
        OS os = env.getOS();
        CPUArchitecture cpuArchitecture = env.getCPUArchitecture();
        if (!os.equals(OS.UNSUPPORTED) && !cpuArchitecture.equals(CPUArchitecture.UNSUPPORTED)) {
            hashFiles = new ArrayList<>(hashFiles);
            Path platform = Path.of(PythonResourcePlatform.resourceDirectory(os, cpuArchitecture));
            hashFiles.add(platform.resolve(VERSIONS_SHA256));
            hashFiles.add(platform.resolve(NATIVE_SHA256));
        }
        boolean filtered = include != null || exclude != null;
        String cacheSuffix = PythonResourcePlatform.cacheSuffix();
        StringBuilder versionInputs = new StringBuilder();
        if (filtered) {
            versionInputs.append(os).append('\n').append(cpuArchitecture).append('\n').append(cacheSuffix);
        }
        for (Path hashFile : hashFiles) {
            try {
                String hash = env.readResourceLines(BASE_PATH.resolve(hashFile)).get(0);
                if (filtered) {
                    versionInputs.append('\n').append(hash);
                } else {
                    versionInputs.append(hash, 0, 8);
                }
            } catch (IOException | IndexOutOfBoundsException | InvalidPathException e) {
                throw CompilerDirectives.shouldNotReachHere(e);
            }
        }
        if (!filtered) {
            // Reuse existing cache directories for unfiltered extraction.
            return versionInputs.append(cacheSuffix).toString();
        }
        versionInputs.append('\n').append(versionPattern(include)).append('\n').append(versionPattern(exclude));

        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(versionInputs.toString().getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw CompilerDirectives.shouldNotReachHere(e);
        }
    }

    private static String versionPattern(String pattern) {
        // A pattern can contain newlines. Its length keeps adjacent values distinct.
        return pattern == null ? "-" : pattern.length() + ":" + pattern;
    }
}
