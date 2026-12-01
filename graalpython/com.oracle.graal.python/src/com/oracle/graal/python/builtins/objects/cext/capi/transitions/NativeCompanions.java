/*
 * Copyright (c) 2022, 2026, Oracle and/or its affiliates. All rights reserved.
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
package com.oracle.graal.python.builtins.objects.cext.capi.transitions;

import static com.oracle.graal.python.builtins.objects.cext.structs.CStructAccess.readIntField;

import com.oracle.graal.python.builtins.objects.PNone;
import com.oracle.graal.python.builtins.objects.PythonAbstractObject;
import com.oracle.graal.python.builtins.objects.cext.capi.CApiContext;
import com.oracle.graal.python.builtins.objects.cext.capi.transitions.CApiTransitions.HandleContext;
import com.oracle.graal.python.builtins.objects.cext.capi.transitions.CApiTransitions.HandlePointerConverter;
import com.oracle.graal.python.builtins.objects.cext.structs.CFields;
import com.oracle.graal.python.builtins.objects.object.PythonObject;
import com.oracle.graal.python.builtins.objects.str.PString;
import com.oracle.graal.python.runtime.PythonContext;
import com.oracle.truffle.api.CompilerAsserts;
import com.oracle.truffle.api.CompilerDirectives;
import com.oracle.truffle.api.nodes.Node;

/**
 * Operations on the native companions of managed objects. The stateless implementation is selected
 * once, at image build time (or class initialization on the JVM). Ordinary object creation uses
 * {@link CreateNativeCompanionNode}; ownership updates use {@link CApiTransitions.UpdateNativeOwnershipNode}
 * and {@link CApiTransitions.UpdateNativeCompanionOwnershipNode}. Their backend implementations own
 * their cached nodes and profiles.
 * Each backend also owns its rooting, lookup and cleanup operations.
 * Tagged immediates and allocation of full off-heap replacement structs remain in CApiTransitions.
 */
public abstract class NativeCompanions {

    /**
     * Ownership of a live companion. These states describe reachability, not address stability:
     * pinning alone does not establish a root. No extra state is stored on individual objects.
     */
    enum Ownership {
        /** Only managed reachability keeps the object alive; the companion need not be rooted. */
        MANAGED_ONLY,
        /** Native references root both the companion and its managed referent. */
        NATIVE_OWNED,
        /**
         * Cycle collection has weakened the managed referent. Outstanding native references still
         * require the companion to survive, but must not keep the managed cycle alive.
         */
        GC_WEAK,
        /** Permanently rooted until context teardown; ordinary ownership updates are ignored. */
        IMMORTAL;

        static Ownership fromRefCount(long refCount) {
            if (refCount == PythonObject.IMMORTAL_REFCNT) {
                return IMMORTAL;
            }
            return refCount > PythonObject.MANAGED_REFCNT ? NATIVE_OWNED : MANAGED_ONLY;
        }

        boolean requiresNativeRoot() {
            return this == NATIVE_OWNED || this == IMMORTAL;
        }
    }

    /** Why ownership is being updated, independently of the resulting reference count. */
    enum OwnershipTransition {
        /** Synchronize roots with the refcount while preserving the companion's identity. */
        REFCOUNT_CHANGED,
        /**
         * A C return value transfers its reference to managed code. If no native owner remains,
         * the backend may reclaim the companion when it can safely detach it.
         */
        RETURN_TO_MANAGED,
        /**
         * Break a mixed managed/native cycle. The caller has already cleared the native GC links;
         * this operation must not mutate the list being traversed or reclaim native-owned memory.
         */
        WEAKEN_FOR_GC;

        Ownership targetOwnership(long refCount) {
            Ownership ownership = Ownership.fromRefCount(refCount);
            if (ownership == Ownership.IMMORTAL) {
                return ownership;
            }
            return this == WEAKEN_FOR_GC && ownership == Ownership.NATIVE_OWNED ? Ownership.GC_WEAK : ownership;
        }
    }

    NativeCompanions() {
    }

    public static NativeCompanions get() {
        return NativeImagePinningSupport.INSTANCE;
    }

    /** Creates the selected backend's context, including the shared native state. */
    abstract HandleContext createHandleContext(boolean useShadowTable);

    /** Compatibility support for the internal companion diagnostic builtins. */
    public abstract Object getDebugId(PythonContext context, Object object);

    public abstract boolean isStrongDebugReference(Node node, PythonContext context, Object id);

    /** Assertion helper for companion attachment and native ownership after a transition. */
    boolean verifyReference(PythonObject object, long pointer) {
        return true;
    }

    public boolean verifyRefcount(long pointer, long expectedRefcount) {
        return true;
    }

    /** Best-effort check for freed native storage, independent of managed referent reachability. */
    public abstract boolean isFreed(PythonContext context, long pointer);

    /** Loads a referent, allowing null for collected references and optionally for missing stubs. */
    abstract PythonAbstractObject load(PythonContext context, long pointer, boolean allowMissing);

    PythonAbstractObject loadForTransition(PythonContext context, long pointer) {
        return load(context, pointer, true);
    }

    /** Resolves a live companion; a collected or freed referent is an internal error. */
    public final PythonAbstractObject resolve(PythonContext context, long pointer) {
        assertCompanionPointer(pointer);
        PythonAbstractObject object = load(context, pointer, false);
        if (object == null) {
            CompilerDirectives.transferToInterpreterAndInvalidate();
            throw CompilerDirectives.shouldNotReachHere("reference was collected: " + Long.toHexString(pointer));
        }
        return object;
    }

    /** Resolves a transition, mapping collected referents to the native NULL sentinel during GC. */
    final PythonAbstractObject resolveForTransition(PythonContext context, long pointer) {
        assertCompanionPointer(pointer);
        PythonAbstractObject object = loadForTransition(context, pointer);
        if (object == null) {
            if (readIntField(context.getCApiContext().getGCState(), CFields.GCState__collecting) == 1) {
                return PNone.NO_VALUE;
            }
            CompilerDirectives.transferToInterpreterAndInvalidate();
            throw CompilerDirectives.shouldNotReachHere("reference was collected: " + Long.toHexString(pointer));
        }
        return object;
    }

    /** GC traversal may encounter a companion whose referent has already died. */
    final PythonAbstractObject resolveForGC(PythonContext context, long pointer) {
        assertCompanionPointer(pointer);
        return load(context, pointer, true);
    }

    static void assertCompanionPointer(long pointer) {
        assert HandlePointerConverter.pointsToPyHandleSpace(pointer);
        assert !HandlePointerConverter.pointsToPyIntHandle(pointer);
        assert !HandlePointerConverter.pointsToPyFloatHandle(pointer);
    }

    /** Releases all backend roots during finalization without running guest code. */
    public final void freeAll(PythonContext context) {
        CompilerAsserts.neverPartOfCompilation();
        assert context.ownsGil();
        assert context.isFinalizing();
        releaseAll(context);
    }

    abstract void releaseAll(PythonContext context);

    abstract long allocateSingleton(Node inliningTarget, PythonAbstractObject object, Object type, long initialRefCount);

    public abstract long allocateUnicode(PString string, long initialRefCount, long length, long byteLength, int charSize, boolean ascii, long allocationSize);

    public abstract long allocateUnicodeData(PString string, long size);

    public abstract long allocateUnicodeUtf8(PString string, long size);

    /** Owner to retain in a native Unicode view; pinned arrays can outlive their companions. */
    public abstract Object getUnicodeDataOwner(PString string);

    /**
     * Prevents eager reclamation of Unicode storage shared by a native view, including across
     * ownership transfers. Called only when materialization shares the native buffer. The view
     * must retain {@link #getUnicodeDataOwner(PString)} for its lifetime.
     */
    public abstract void prepareUnicodeDataView(PString string);

    /**
     * Releases a companion during explicit wrapper teardown. The caller must hold the GIL and
     * supply a valid tagged companion pointer, excluding tagged immediates. This is not a
     * refcount decrement: the caller must ensure that no subsequent access needs the companion.
     * Neither this method nor {@link #free} clears the managed object's stored native pointer;
     * the caller must detach it or ensure that the managed object will no longer use it.
     *
     * The handle-table backend requires an existing table entry and storage that can be freed
     * without a GC header. It removes the entry and calls {@code free(context, pointer, false)},
     * immediately invalidating the pointer. No reference-queue cleanup may later free it again.
     *
     * The pinned backend releases only companions with a strong native root. Such a companion
     * must already be untracked by native GC; release removes its root and clears its managed
     * referent. Other companions are left unchanged. Pinned storage is not explicitly freed:
     * reclamation follows managed reachability, so release does not guarantee immediate pointer
     * invalidation or reclamation. Callers must nevertheless stop using the released pointer.
     */
    abstract void release(CApiContext context, long pointer);

    /**
     * Performs final companion cleanup without running guest destructors or decrementing the
     * refcount. The caller must hold the GIL, supply a valid tagged companion pointer (not a
     * tagged immediate), and ensure that no subsequent access needs the companion.
     * This operation does not clear the managed object's stored native pointer.
     *
     * For the handle-table backend, the caller must already have removed the table entry and
     * detached any managed object that can still be used. No live view may depend on the stub's
     * buffers. This method frees the Unicode buffers, if present, and the stub allocation,
     * immediately invalidating their addresses. The
     * {@code gc} argument specifies whether the allocation has a GC header and requires GC
     * unlinking and deallocation; it does not indicate whether cleanup was triggered by GC.
     *
     * For the pinned backend, {@code gc} must be false and the companion must have a strong
     * native root and already be untracked by native GC. This method removes that root and
     * clears the companion's managed referent. It permits collection rather than explicitly
     * freeing storage; remaining managed references, including retained Unicode data arrays,
     * determine when storage can be reclaimed. The pointer must not be used after this call.
     */
    abstract void free(CApiContext context, long pointer, boolean gc);

}
