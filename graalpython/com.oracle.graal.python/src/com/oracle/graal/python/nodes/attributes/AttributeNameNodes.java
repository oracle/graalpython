/*
 * Copyright (c) 2025, 2026, Oracle and/or its affiliates. All rights reserved.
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
package com.oracle.graal.python.nodes.attributes;

import com.oracle.graal.python.builtins.objects.PNone;
import com.oracle.graal.python.builtins.objects.cext.PythonAbstractNativeObject;
import com.oracle.graal.python.builtins.objects.common.HashingCollectionNodes.GetItemNode;
import com.oracle.graal.python.builtins.objects.common.HashingCollectionNodes.SetItemNode;
import com.oracle.graal.python.builtins.objects.dict.PDict;
import com.oracle.graal.python.builtins.objects.object.PythonObject;
import com.oracle.graal.python.builtins.objects.str.PString;
import com.oracle.graal.python.builtins.objects.str.StringNodes.CastToTruffleStringChecked1Node;
import com.oracle.graal.python.lib.PyObjectHashNode;
import com.oracle.graal.python.nodes.ErrorMessages;
import com.oracle.graal.python.nodes.PGuards;
import com.oracle.graal.python.nodes.object.GetDictIfExistsNode;
import com.oracle.graal.python.nodes.object.GetDictIfMaterializedNode;
import com.oracle.graal.python.runtime.exception.PException;
import com.oracle.truffle.api.HostCompilerDirectives.InliningCutoff;
import com.oracle.truffle.api.dsl.Bind;
import com.oracle.truffle.api.dsl.Cached;
import com.oracle.truffle.api.dsl.GenerateInline;
import com.oracle.truffle.api.dsl.GenerateUncached;
import com.oracle.truffle.api.dsl.ImportStatic;
import com.oracle.truffle.api.dsl.Specialization;
import com.oracle.truffle.api.frame.Frame;
import com.oracle.truffle.api.nodes.Node;
import com.oracle.truffle.api.profiles.InlinedConditionProfile;
import com.oracle.truffle.api.strings.TruffleString;

@ImportStatic(PGuards.class)
public final class AttributeNameNodes {

    private AttributeNameNodes() {
    }

    public static boolean isStrSubclassAttributeName(Object keyObj) {
        return keyObj instanceof PString string && !PGuards.isBuiltinPString(string);
    }

    /**
     * Like {@link LookupAttributeInMRONode.Dynamic#execute(Frame, Object, TruffleString)}, but for
     * type lookup during {@code tp_getattro} when the attribute name may be a {@code str}
     * subclass. CPython hashes the name for type lookup and treats a failure as a miss.
     */
    @GenerateInline
    @GenerateUncached
    @ImportStatic(AttributeNameNodes.class)
    public abstract static class LookupAttributeInMROForGetAttrNode extends Node {

        public abstract Object execute(Frame frame, Node inliningTarget, Object type, Object keyObj, TruffleString key);

        @Specialization(guards = "!isStrSubclassAttributeName(keyObj)")
        static Object exactName(Frame frame, Node inliningTarget, Object type, @SuppressWarnings("unused") Object keyObj, TruffleString key,
                        @Cached LookupAttributeInMRONode.Dynamic lookup) {
            return lookup.execute(frame, type, key);
        }

        @Specialization(guards = "isStrSubclassAttributeName(keyObj)")
        @InliningCutoff
        static Object strSubclass(Frame frame, Node inliningTarget, Object type, Object keyObj, TruffleString key,
                        @Cached LookupAttributeInMRONode.Dynamic lookup,
                        @Cached PyObjectHashNode hashNode) {
            try {
                hashNode.execute(frame, inliningTarget, keyObj);
            } catch (PException e) {
                return PNone.NO_VALUE;
            }
            return lookup.execute(frame, type, key);
        }
    }

    /**
     * Reads an instance attribute for {@code tp_getattro}. Uses the original name object for
     * instance-dict lookup so {@code str} subclasses can run {@code __hash__}.
     */
    @GenerateInline
    @GenerateUncached
    @ImportStatic(AttributeNameNodes.class)
    public abstract static class ReadInstanceAttributeForGetAttrNode extends Node {

        public abstract Object execute(Frame frame, Node inliningTarget, Object object, Object keyObj, TruffleString key);

        @Specialization(guards = "!isStrSubclassAttributeName(keyObj)")
        static Object exactName(Frame frame, @SuppressWarnings("unused") Node inliningTarget, Object object, @SuppressWarnings("unused") Object keyObj, TruffleString key,
                        @Cached(inline = false) ReadAttributeFromObjectNode read) {
            return read.execute(frame, object, key);
        }

        @Specialization(guards = "isStrSubclassAttributeName(keyObj)")
        static Object strSubclass(Frame frame, Node inliningTarget, Object object, Object keyObj, TruffleString key,
                        @Cached GetDictIfMaterializedNode getMaterializedDict,
                        @Cached GetDictIfExistsNode getDictIfExists,
                        @Cached GetItemNode getDictItem,
                        @Cached CastToTruffleStringChecked1Node castToString,
                        @Cached PyObjectHashNode hashNode,
                        @Cached(inline = false) ReadAttributeFromObjectNode read,
                        @Cached InlinedConditionProfile hasDictProfile) {
            if (object instanceof PythonObject pythonObject) {
                PDict dict = getMaterializedDict.execute(pythonObject);
                if (hasDictProfile.profile(inliningTarget, dict != null)) {
                    Object value = getDictItem.execute(frame, inliningTarget, dict, keyObj);
                    return value == null ? PNone.NO_VALUE : value;
                }
                hashNode.execute(frame, inliningTarget, keyObj);
                return read.execute(frame, object, key);
            } else if (object instanceof PythonAbstractNativeObject nativeObject) {
                PDict dict = getDictIfExists.execute(nativeObject);
                if (hasDictProfile.profile(inliningTarget, dict != null)) {
                    Object value = getDictItem.execute(frame, inliningTarget, dict, keyObj);
                    return value == null ? PNone.NO_VALUE : value;
                }
                hashNode.execute(frame, inliningTarget, keyObj);
                return read.execute(frame, object, key);
            }
            return PNone.NO_VALUE;
        }
    }

    /**
     * Reads an instance attribute during {@code setattr}. CPython does not propagate {@code
     * __hash__} failures from instance reads during set; failures are treated as a miss.
     */
    @GenerateInline
    @GenerateUncached
    @ImportStatic(AttributeNameNodes.class)
    public abstract static class ReadInstanceAttributeForSetAttrNode extends Node {

        public abstract Object execute(Frame frame, Node inliningTarget, Object object, Object keyObj, TruffleString key);

        @Specialization(guards = "!isStrSubclassAttributeName(keyObj)")
        static Object exactName(Frame frame, @SuppressWarnings("unused") Node inliningTarget, Object object, @SuppressWarnings("unused") Object keyObj, TruffleString key,
                        @Cached(inline = false) ReadAttributeFromObjectNode read) {
            return read.execute(frame, object, key);
        }

        @Specialization(guards = "isStrSubclassAttributeName(keyObj)")
        static Object strSubclass(Frame frame, Node inliningTarget, Object object, Object keyObj, TruffleString key,
                        @Cached GetDictIfMaterializedNode getMaterializedDict,
                        @Cached GetDictIfExistsNode getDictIfExists,
                        @Cached GetItemNode getDictItem,
                        @Cached(inline = false) ReadAttributeFromObjectNode read,
                        @Cached InlinedConditionProfile hasDictProfile) {
            if (object instanceof PythonObject pythonObject) {
                PDict dict = getMaterializedDict.execute(pythonObject);
                if (hasDictProfile.profile(inliningTarget, dict != null)) {
                    try {
                        Object value = getDictItem.execute(frame, inliningTarget, dict, keyObj);
                        return value == null ? PNone.NO_VALUE : value;
                    } catch (PException e) {
                        return PNone.NO_VALUE;
                    }
                }
            } else if (object instanceof PythonAbstractNativeObject nativeObject) {
                PDict dict = getDictIfExists.execute(nativeObject);
                if (hasDictProfile.profile(inliningTarget, dict != null)) {
                    try {
                        Object value = getDictItem.execute(frame, inliningTarget, dict, keyObj);
                        return value == null ? PNone.NO_VALUE : value;
                    } catch (PException e) {
                        return PNone.NO_VALUE;
                    }
                }
            }
            return read.execute(frame, object, key);
        }
    }

    /**
     * Writes an instance attribute for {@code setattr} with a {@code str} subclass name. Returns
     * {@code true} when the write succeeded.
     */
    @GenerateInline
    @GenerateUncached
    @ImportStatic(AttributeNameNodes.class)
    public abstract static class WriteInstanceAttributeForSetAttrNode extends Node {

        public abstract boolean execute(Frame frame, Node inliningTarget, Object object, Object keyObj, TruffleString key, Object value);

        @Specialization(guards = "!isStrSubclassAttributeName(keyObj)")
        static boolean exactName(@SuppressWarnings("unused") Frame frame, @SuppressWarnings("unused") Node inliningTarget, Object object, @SuppressWarnings("unused") Object keyObj,
                        TruffleString key, Object value,
                        @Cached WriteAttributeToObjectNode stringWrite) {
            return stringWrite.execute(object, key, value);
        }

        @Specialization(guards = "isStrSubclassAttributeName(keyObj)")
        @InliningCutoff
        static boolean strSubclass(Frame frame, Node inliningTarget, Object object, Object keyObj, TruffleString key, Object value,
                        @Bind("object") Object boundObject,
                        @Cached GetDictIfMaterializedNode getMaterializedDict,
                        @Cached SetItemNode setDictItem,
                        @Cached PyObjectHashNode hashNode,
                        @Cached WriteAttributeToObjectNode stringWrite,
                        @Cached InlinedConditionProfile hasDictProfile) {
            if (boundObject instanceof PythonObject pythonObject) {
                PDict dict = getMaterializedDict.execute(pythonObject);
                if (hasDictProfile.profile(inliningTarget, dict != null)) {
                    try {
                        setDictItem.execute(frame, inliningTarget, dict, keyObj, value);
                        return true;
                    } catch (PException e) {
                        return false;
                    }
                }
            }
            try {
                hashNode.execute(frame, inliningTarget, keyObj);
            } catch (PException e) {
                return false;
            }
            return stringWrite.execute(object, key, value);
        }
    }
}