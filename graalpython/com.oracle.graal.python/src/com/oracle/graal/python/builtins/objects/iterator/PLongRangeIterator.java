/*
 * Copyright (c) 2026, 2026, Oracle and/or its affiliates. All rights reserved.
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
package com.oracle.graal.python.builtins.objects.iterator;

import java.math.BigInteger;

import com.oracle.graal.python.PythonLanguage;
import com.oracle.graal.python.builtins.objects.ints.PInt;
import com.oracle.graal.python.builtins.objects.range.PBigRange;
import com.oracle.graal.python.runtime.object.PFactory;
import com.oracle.truffle.api.object.Shape;

public final class PLongRangeIterator extends PWideRangeIterator {
    private final long step;
    private long start;
    private long remaining;

    public PLongRangeIterator(Object clazz, Shape instanceShape, long start, long step, long remaining) {
        super(clazz, instanceShape);
        this.start = start;
        this.step = step;
        this.remaining = remaining;
    }

    public boolean hasNext() {
        return !isExhausted() && remaining > 0;
    }

    public long nextLong() {
        assert hasNext();
        long result = start;
        start += step;
        remaining--;
        return result;
    }

    PBigRange createRangeForPickling(PythonLanguage language) {
        long stop = start + remaining * step;
        return PFactory.createBigRange(language, PFactory.createInt(language, start), PFactory.createInt(language, stop),
                        PFactory.createInt(language, step), PFactory.createInt(language, remaining));
    }

    long getRemainingLength() {
        return remaining;
    }

    void advance(long count) {
        long skip = Math.min(Math.max(count, 0), remaining);
        start += skip * step;
        remaining -= skip;
    }

    @Override
    void restoreState(BigInteger index) {
        assert index.signum() >= 0;
        // An index outside the long range skips every remaining element.
        advance(PInt.bigIntegerFitsInLong(index) ? PInt.longValue(index) : remaining);
    }
}
