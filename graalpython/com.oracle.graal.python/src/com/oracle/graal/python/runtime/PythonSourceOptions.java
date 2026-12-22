/*
 * Copyright (c) 2026, Oracle and/or its affiliates. All rights reserved.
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
package com.oracle.graal.python.runtime;

import org.graalvm.options.OptionCategory;
import org.graalvm.options.OptionDescriptors;
import org.graalvm.options.OptionKey;
import org.graalvm.options.OptionStability;
import org.graalvm.options.OptionType;

import com.oracle.graal.python.PythonLanguage;
import com.oracle.truffle.api.Option;

@Option.Group(PythonLanguage.ID)
public final class PythonSourceOptions {
    private PythonSourceOptions() {
    }

    @Option(category = OptionCategory.USER, stability = OptionStability.STABLE, help = "Optimization level used when compiling this source") //
    public static final OptionKey<Integer> Optimize = new OptionKey<>(-1);

    @Option(category = OptionCategory.EXPERT, stability = OptionStability.STABLE, help = "Compiler flags used when compiling this source") //
    public static final OptionKey<Integer> Flags = new OptionKey<>(0);

    @Option(category = OptionCategory.INTERNAL, stability = OptionStability.STABLE, usageSyntax = "file|eval|single", //
                    help = "Compilation kind for this source. An empty value selects normal top-level execution.") //
    public static final OptionKey<String> Kind = new OptionKey<>("", new OptionType<>("PythonCompilationKind", value -> switch (value) {
        case "", "file", "eval", "single" -> value;
        default -> throw new IllegalArgumentException("Expected file, eval, single, or an empty value.");
    }));

    @Option(category = OptionCategory.INTERNAL, stability = OptionStability.STABLE, help = "Filename given to compile() for this source, reported instead of the source path") //
    public static final OptionKey<String> Filename = new OptionKey<>("");

    @Option(category = OptionCategory.USER, stability = OptionStability.STABLE, help = "Run this source with a fresh globals dictionary instead of the main module globals") //
    public static final OptionKey<Boolean> NewGlobals = new OptionKey<>(false);

    @Option(category = OptionCategory.INTERNAL, stability = OptionStability.STABLE, help = "Do not expose this source as a Python frame") //
    public static final OptionKey<Boolean> NoPythonFrame = new OptionKey<>(false);

    @Option(category = OptionCategory.INTERNAL, stability = OptionStability.STABLE, help = "Register this source with linecache before execution") //
    public static final OptionKey<Boolean> RegisterSource = new OptionKey<>(false);

    public static final OptionDescriptors DESCRIPTORS = new PythonSourceOptionsOptionDescriptors();
}
