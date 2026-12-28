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
package com.oracle.graal.python.lib;

import com.oracle.graal.python.builtins.objects.common.ForeignHashingStorage;
import com.oracle.graal.python.builtins.objects.common.HashingCollectionNodes.SetItemWithHashNode;
import com.oracle.graal.python.builtins.objects.common.HashingStorage;
import com.oracle.graal.python.builtins.objects.common.HashingStorageNodes.HashingStorageSetItem;
import com.oracle.graal.python.builtins.objects.dict.DictNodes;
import com.oracle.graal.python.builtins.objects.dict.PDict;
import com.oracle.graal.python.nodes.PGuards;
import com.oracle.truffle.api.dsl.Bind;
import com.oracle.truffle.api.dsl.Cached;
import com.oracle.truffle.api.dsl.Fallback;
import com.oracle.truffle.api.dsl.GenerateCached;
import com.oracle.truffle.api.dsl.GenerateInline;
import com.oracle.truffle.api.dsl.GenerateUncached;
import com.oracle.truffle.api.dsl.ImportStatic;
import com.oracle.truffle.api.dsl.NeverDefault;
import com.oracle.truffle.api.dsl.Specialization;
import com.oracle.truffle.api.frame.Frame;
import com.oracle.truffle.api.nodes.Node;
import com.oracle.truffle.api.profiles.InlinedBranchProfile;
import com.oracle.truffle.api.strings.TruffleString;

/** Equivalent to {@code PyDict_SetItem} and {@code PyDict_SetItemString}. */
@GenerateUncached
@GenerateInline
@GenerateCached(false)
@ImportStatic(PGuards.class)
public abstract class PyDictSetItem extends Node {
    public abstract void execute(Frame frame, Node inliningTarget, Object dict, Object key, Object value);

    public abstract void execute(Frame frame, Node inliningTarget, PDict dict, Object key, Object value);

    public final void execute(Node inliningTarget, PDict dict, TruffleString key, Object value) {
        execute(null, inliningTarget, dict, key, value);
    }

    public static void executeUncached(PDict dict, Object key, Object value) {
        getUncached().execute(null, null, dict, key, value);
    }

    @Specialization(guards = "isDynamicStorage(storage)")
    static void doDynamicString(Node inliningTarget, PDict dict, TruffleString key, Object value,
                    @Bind("dict.getDictStorage()") HashingStorage storage,
                    @Cached HashingStorageSetItem setItem,
                    @Cached InlinedBranchProfile updateProfile) {
        HashingStorage result = setItem.execute(inliningTarget, storage, key, value);
        if (result != storage) {
            updateProfile.enter(inliningTarget);
            dict.setDictStorage(result);
        }
    }

    @Specialization
    static void doManaged(Frame frame, Node inliningTarget, PDict dict, Object key, Object value,
                    @Cached PyObjectHashNode hashNode,
                    @Cached SetItemWithHashNode setItem) {
        setItem.execute(frame, inliningTarget, dict, key, hashNode.execute(frame, inliningTarget, key), value);
    }

    @Fallback
    static void doForeign(Node inliningTarget, Object dict, Object key, Object value,
                    @Cached DictNodes.GetDictStorageNode getStorageNode,
                    @Cached ForeignHashingStorage.PutNode setItem) {
        setItem.execute(inliningTarget, (ForeignHashingStorage) getStorageNode.execute(inliningTarget, dict), key, value);
    }

    @NeverDefault
    public static PyDictSetItem getUncached() {
        return PyDictSetItemNodeGen.getUncached();
    }

    @GenerateInline(false)
    @GenerateUncached
    public abstract static class CachedPyDictSetItem extends Node {
        public abstract void execute(Frame frame, PDict dict, Object key, Object value);

        @Specialization
        static void doIt(Frame frame, PDict dict, Object key, Object value,
                        @Bind Node inliningTarget,
                        @Cached PyDictSetItem setItem) {
            setItem.execute(frame, inliningTarget, dict, key, value);
        }
    }
}
