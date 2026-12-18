/*
 * Copyright (c) 2017, 2026, Oracle and/or its affiliates. All rights reserved.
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
import com.oracle.graal.python.builtins.objects.common.HashingCollectionNodes.GetItemStringKeyNode;
import com.oracle.graal.python.builtins.objects.dict.PDict;
import com.oracle.graal.python.builtins.objects.object.PythonObject;
import com.oracle.graal.python.nodes.PGuards;
import com.oracle.graal.python.nodes.PNodeWithContext;
import com.oracle.graal.python.nodes.object.GetDictIfExistsNode;
import com.oracle.graal.python.nodes.object.GetDictIfMaterializedNode;
import com.oracle.graal.python.util.PythonUtils;
import com.oracle.truffle.api.dsl.Bind;
import com.oracle.truffle.api.dsl.Cached;
import com.oracle.truffle.api.dsl.Cached.Shared;
import com.oracle.truffle.api.dsl.GenerateInline;
import com.oracle.truffle.api.dsl.GenerateUncached;
import com.oracle.truffle.api.dsl.ImportStatic;
import com.oracle.truffle.api.dsl.NeverDefault;
import com.oracle.truffle.api.dsl.ReportPolymorphism;
import com.oracle.truffle.api.dsl.Specialization;
import com.oracle.truffle.api.frame.Frame;
import com.oracle.truffle.api.nodes.Node;
import com.oracle.truffle.api.object.PropertyGetter;
import com.oracle.truffle.api.object.Shape;
import com.oracle.truffle.api.profiles.InlinedConditionProfile;
import com.oracle.truffle.api.strings.TruffleString;

/**
 * See {@link ReadAttributeFromModuleNode} which is much simpler for modules.
 */
@ReportPolymorphism
@GenerateUncached
@GenerateInline(false)
@ImportStatic({PGuards.class, PythonUtils.class})
public abstract class ReadAttributeFromObjectNode extends PNodeWithContext {

    @NeverDefault
    public static ReadAttributeFromObjectNode create() {
        return ReadAttributeFromObjectNodeGen.create();
    }

    public static ReadAttributeFromObjectNode getUncached() {
        return ReadAttributeFromObjectNodeGen.getUncached();
    }

    public abstract Object execute(Frame frame, Object object, TruffleString key);

    public abstract Object execute(Frame frame, PythonObject object, TruffleString key);

    public abstract Object execute(Frame frame, PythonAbstractNativeObject object, TruffleString key);

    // fast-path for objects without "materialized" dict
    @Specialization(guards = {"!hasMaterializedDict(cachedShape)", "key == cachedKey", "getter != null", "getter.accepts(object)"}, limit = "2")
    static Object readDirect(PythonObject object, TruffleString key,
                    @Bind Node inliningTarget,
                    @Cached("object.getShape()") Shape cachedShape,
                    @Cached("key") TruffleString cachedKey,
                    @Cached("getPropertyGetterWithFinalAssumption(cachedShape, key)") PropertyGetter getter,
                    @Cached ReadAttributeFromPythonObjectNode.ReceiverCast receiverCastNode) {
        assert object.checkDictFlags();
        return getter.get(receiverCastNode.execute(inliningTarget, object));
    }

    // any python object attribute read
    @Specialization(replaces = "readDirect")
    static Object readObjectAttribute(Frame frame, PythonObject object, TruffleString key,
                    @Bind Node inliningTarget,
                    @Shared @Cached InlinedConditionProfile profileHasDict,
                    @Cached GetDictIfMaterializedNode getDict,
                    @Shared @Cached(inline = true) ReadAttributeFromPythonObjectNode readAttributeFromPythonObjectNode,
                    @Shared @Cached GetItemStringKeyNode getItem) {
        var dict = getDict.execute(object);
        assert object.checkDictFlags(dict);
        if (profileHasDict.profile(inliningTarget, dict == null)) {
            return readAttributeFromPythonObjectNode.execute(inliningTarget, object, key);
        } else {
            Object value = getItem.execute(frame, inliningTarget, dict, key);
            if (value == null) {
                return PNone.NO_VALUE;
            } else {
                return value;
            }
        }
    }

    @Specialization
    static Object readNativeObject(Frame frame, PythonAbstractNativeObject object, TruffleString key,
                    @Bind Node inliningTarget,
                    @Cached GetDictIfExistsNode getDict,
                    @Shared @Cached GetItemStringKeyNode getItem) {
        PDict dict = getDict.execute(object);
        if (dict != null) {
            Object result = getItem.execute(frame, inliningTarget, dict, key);
            if (result != null) {
                return result;
            }
        }
        return PNone.NO_VALUE;
    }

    // foreign object or primitive
    @Specialization(guards = {"!isPythonObject(object)", "!isNativeObject(object)"})
    static Object readForeignOrPrimitive(Object object, TruffleString key) {
        // Foreign members are tried after the regular attribute lookup, see
        // ForeignObjectBuiltins.GetAttributeNode. If we looked them up here
        // they would get precedence over attributes in the MRO.
        return PNone.NO_VALUE;
    }

}
