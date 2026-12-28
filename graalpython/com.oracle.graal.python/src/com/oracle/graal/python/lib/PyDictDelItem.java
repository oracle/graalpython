/*
 * Copyright (c) 2021, 2026, Oracle and/or its affiliates. All rights reserved.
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

import com.oracle.graal.python.builtins.PythonBuiltinClassType;
import com.oracle.graal.python.builtins.objects.common.ForeignHashingStorage;
import com.oracle.graal.python.builtins.objects.common.HashingCollectionNodes.PopItemWithHashNode;
import com.oracle.graal.python.builtins.objects.dict.DictNodes;
import com.oracle.graal.python.builtins.objects.dict.PDict;
import com.oracle.graal.python.lib.PyDictDelItemNodeGen.IfExistsNodeGen;
import com.oracle.graal.python.nodes.PRaiseNode;
import com.oracle.truffle.api.dsl.Cached;
import com.oracle.truffle.api.dsl.Fallback;
import com.oracle.truffle.api.dsl.GenerateCached;
import com.oracle.truffle.api.dsl.GenerateInline;
import com.oracle.truffle.api.dsl.GenerateUncached;
import com.oracle.truffle.api.dsl.Specialization;
import com.oracle.truffle.api.frame.Frame;
import com.oracle.truffle.api.nodes.Node;

/** Equivalent to {@code PyDict_DelItem}. Raises {@code KeyError} if the key is absent. */
@GenerateUncached
@GenerateInline
@GenerateCached(false)
public abstract class PyDictDelItem extends Node {
    public abstract void execute(Frame frame, Node inliningTarget, PDict dict, Object key);

    public abstract void execute(Frame frame, Node inliningTarget, Object dict, Object key);

    @Specialization
    static void delItem(Frame frame, Node inliningTarget, Object dict, Object key,
                    @Cached IfExists delItem,
                    @Cached PRaiseNode raiseNode) {
        if (!delItem.execute(frame, inliningTarget, dict, key)) {
            throw raiseNode.raise(inliningTarget, PythonBuiltinClassType.KeyError, new Object[]{key});
        }
    }

    /** Returns whether the key was removed. Hashing and comparison errors propagate. */
    @GenerateUncached
    @GenerateInline
    @GenerateCached(false)
    public abstract static class IfExists extends Node {
        public abstract boolean execute(Frame frame, Node inliningTarget, Object dict, Object key);

        public abstract boolean execute(Frame frame, Node inliningTarget, PDict dict, Object key);

        public static boolean executeUncached(PDict dict, Object key) {
            return IfExistsNodeGen.getUncached().execute(null, null, dict, key);
        }

        @Specialization
        static boolean doManaged(Frame frame, Node inliningTarget, PDict dict, Object key,
                        @Cached PyObjectHashNode hashNode,
                        @Cached PopItemWithHashNode removeItem) {
            long hash = hashNode.execute(frame, inliningTarget, key);
            return removeItem.execute(frame, inliningTarget, dict, key, hash) != null;
        }

        @Fallback
        static boolean doForeign(Node inliningTarget, Object dict, Object key,
                        @Cached DictNodes.GetDictStorageNode getStorageNode,
                        @Cached ForeignHashingStorage.RemoveNode removeNode) {
            return removeNode.execute(inliningTarget, (ForeignHashingStorage) getStorageNode.execute(inliningTarget, dict), key);
        }
    }
}
