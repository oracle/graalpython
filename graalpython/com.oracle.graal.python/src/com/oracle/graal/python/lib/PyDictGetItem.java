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

import com.oracle.graal.python.builtins.objects.common.DynamicObjectStorage;
import com.oracle.graal.python.builtins.objects.common.ForeignHashingStorage;
import com.oracle.graal.python.builtins.objects.common.HashingCollectionNodes.GetItemWithHashNode;
import com.oracle.graal.python.builtins.objects.common.HashingStorage;
import com.oracle.graal.python.builtins.objects.dict.DictNodes;
import com.oracle.graal.python.builtins.objects.dict.PDict;
import com.oracle.graal.python.lib.PyDictGetItemNodeGen.CachedPyDictGetItemNodeGen;
import com.oracle.graal.python.nodes.PGuards;
import com.oracle.graal.python.nodes.attributes.ReadAttributeFromPythonObjectNode;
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
import com.oracle.truffle.api.profiles.InlinedConditionProfile;
import com.oracle.truffle.api.strings.TruffleString;

/**
 * Equivalent to {@code PyDict_GetItemWithError}. Returns {@code null} for a missing key and
 * propagates exceptions from hashing and equality checks.
 */
@GenerateUncached
@GenerateInline
@GenerateCached(false)
public abstract class PyDictGetItem extends Node {
    public abstract Object execute(Frame frame, Node inliningTarget, Object dict, Object key);

    public abstract Object execute(Frame frame, Node inliningTarget, PDict dict, Object key);

    public final boolean hasKey(Frame frame, Node inliningTarget, Object dict, Object key) {
        return execute(frame, inliningTarget, dict, key) != null;
    }

    public static Object executeUncached(PDict dict, Object key) {
        return PyDictGetItemNodeGen.getUncached().execute(null, null, dict, key);
    }

    @Specialization
    static Object doString(Frame frame, Node inliningTarget, PDict dict, TruffleString key,
                    @Cached PyDictGetItem.StringKey getItem) {
        return getItem.execute(frame, inliningTarget, dict, key);
    }

    @Specialization
    static Object doManaged(Frame frame, Node inliningTarget, PDict dict, Object key,
                    @Cached PyObjectHashNode hashNode,
                    @Cached GetItemWithHashNode getItem) {
        // The hash callback can replace the storage. The next node reads it after hashing.
        long hash = hashNode.execute(frame, inliningTarget, key);
        return getItem.execute(frame, inliningTarget, dict, key, hash);
    }

    @Fallback
    static Object doForeign(Node inliningTarget, Object dict, Object key,
                    @Cached DictNodes.GetDictStorageNode getStorageNode,
                    @Cached ForeignHashingStorage.GetNode getItem) {
        return getItem.execute(inliningTarget, (ForeignHashingStorage) getStorageNode.execute(inliningTarget, dict), key);
    }

    /**
     * Keep attribute reads small enough for host inlining. String hashing cannot call Python,
     * but key comparison can replace the storage, so the hashed lookup still needs the owner.
     */
    @GenerateUncached
    @GenerateInline
    @GenerateCached(false)
    @ImportStatic(PGuards.class)
    public abstract static class StringKey extends Node {
        public abstract Object execute(Frame frame, Node inliningTarget, PDict dict, TruffleString key);

        @Specialization(guards = "isDynamicStorage(storage)")
        static Object doDynamicString(Node inliningTarget, @SuppressWarnings("unused") PDict dict, TruffleString key,
                        @Bind("dict.getDictStorage()") HashingStorage storage,
                        @Cached ReadAttributeFromPythonObjectNode readKey,
                        @Cached InlinedConditionProfile noValueProfile) {
            return DynamicObjectStorage.GetItemNode.string(inliningTarget, (DynamicObjectStorage) storage, key, readKey, noValueProfile);
        }

        @Fallback
        static Object doHashed(Frame frame, Node inliningTarget, PDict dict, TruffleString key,
                        @Cached TruffleString.HashCodeNode hashCodeNode,
                        @Cached GetItemWithHashNode getItem) {
            return getItem.execute(frame, inliningTarget, dict, key, PyObjectHashNode.hash(key, hashCodeNode));
        }
    }

    @GenerateInline(false)
    @GenerateUncached
    public abstract static class CachedPyDictGetItem extends Node {
        public abstract Object execute(Frame frame, Object dict, Object key);

        @Specialization
        static Object doIt(Frame frame, Object dict, Object key,
                        @Bind Node inliningTarget,
                        @Cached PyDictGetItem getItem) {
            return getItem.execute(frame, inliningTarget, dict, key);
        }

        @NeverDefault
        public static CachedPyDictGetItem create() {
            return CachedPyDictGetItemNodeGen.create();
        }

        public static CachedPyDictGetItem getUncached() {
            return CachedPyDictGetItemNodeGen.getUncached();
        }
    }
}
