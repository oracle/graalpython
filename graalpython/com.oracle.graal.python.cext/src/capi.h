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
#ifndef CAPI_H
#define CAPI_H

#if defined(_MSC_VER) && !defined(__clang__)
#define MUST_INLINE inline
#define NO_INLINE __declspec(noinline)
#else
#define MUST_INLINE __attribute__((always_inline)) inline
#define NO_INLINE __attribute__((noinline))
#endif

#if defined(__GNUC__) && (__GNUC__ > 2) && defined(__OPTIMIZE__)
#  define UNLIKELY(value) __builtin_expect((value), 0)
#  define LIKELY(value) __builtin_expect((value), 1)
#else
#  define UNLIKELY(value) (value)
#  define LIKELY(value) (value)
#endif

#if defined(__GNUC__)
#define THREAD_LOCAL __thread
#elif defined(_MSC_VER)
#define THREAD_LOCAL __declspec(thread)
#else
#error "don't know how to declare thread local variable"
#endif

typedef int (*graalpy_attach_native_thread_func)(void);
typedef void (*graalpy_detach_native_thread_func)(void);

extern graalpy_attach_native_thread_func graalpy_attach_native_thread;
extern graalpy_detach_native_thread_func graalpy_detach_native_thread;

#ifdef MS_WINDOWS
// define the below, otherwise windows' sdk defines complex to _complex and breaks us
#define _COMPLEX_DEFINED
#endif

#define NEEDS_PY_IDENTIFIER

#include "Python.h"
#include "datetime.h"
#include "structmember.h"
#include "frameobject.h"
#include "pycore_moduleobject.h"
#include "pycore_pymem.h"
#include "pycore_fileutils.h"
#include "bytesobject.h"
#include "pycore_global_objects.h" // _PY_NSMALLPOSINTS
#include "pycore_gc.h" // PyGC_Head

#include "graalpy/handles.h"

#define SRC_CS "utf-8"

typedef struct mmap_object mmap_object;
typedef struct _gc_runtime_state GCState; // originally in 'gcmodule.c'

/* Private types are defined here because we need to declare the type cast. */

/* Taken from CPython "Objects/descrobject.c".
 * This struct is actually private to 'descrobject.c' but we need to register
 * it to the managed property type. */
typedef struct {
    PyObject_HEAD
    PyObject *prop_get;
    PyObject *prop_set;
    PyObject *prop_del;
    PyObject *prop_doc;
    int getter_doc;
} propertyobject;

/* GraalPy GC support */

typedef enum {
    GraalPyGC_Cycle_Valid = 0,
    GraalPyGC_Cycle_NoMemory,
    GraalPyGC_Cycle_ReplicationFailed,
    GraalPyGC_Cycle_TraversalFailed
} GraalPyGC_Cycle_State;

typedef struct {
    PyObject **items;
    int32_t n;
    int32_t capacity;
    PyGC_Head *reachable;
    GraalPyGC_Cycle_State state;
} GraalPyGC_Cycle;

Py_LOCAL_SYMBOL void GraalPyPrivate_DebugTrace(void);

typedef struct {
    PyObject_HEAD
    union {
        int32_t i;
        int64_t ensure_padding; /* ensures 8-byte alignment */
    } handle_table_index;
} GraalPyObject;

typedef struct {
    GraalPyObject ob_base;
    Py_ssize_t ob_size;
    PyObject **ob_item;
} GraalPyVarObject;

typedef struct {
    GraalPyObject ob_base;
    double ob_fval;
} GraalPyFloatObject;

typedef struct {
    GraalPyObject ob_base;
    Py_ssize_t length;
    Py_hash_t hash;
    /* Bits 0-2: kind; bit 3: is_ascii; bits 4-5: interned state. */
    uint64_t state;
    Py_ssize_t utf8_length;     /* Number of bytes in utf8, excluding the
                                 * terminating \0. */
    char *utf8;                 /* UTF-8 representation (null-terminated) */
    void *data;
} GraalPyUnicodeObject;

typedef struct gc_generation GCGeneration;

#define GraalPy_CAPI_HELPER_SYMBOL Py_LOCAL_SYMBOL

// {{start CAPI_BUILTINS}}
#include "capi.gen.h"


#define PUBLIC_BUILTIN(NAME, RET, ...) extern Py_LOCAL_SYMBOL RET (*GraalPyPrivate_Upcall_##NAME)(__VA_ARGS__);
#define PRIVATE_BUILTIN(NAME, RET, ...) extern Py_LOCAL_SYMBOL RET (*NAME)(__VA_ARGS__);
CAPI_BUILTINS
#undef PUBLIC_BUILTIN
#undef PRIVATE_BUILTIN

#define GET_SLOT_SPECIAL(OBJ, RECEIVER, NAME, SPECIAL) ( points_to_py_handle_space(OBJ) ? GraalPyPrivate_Get_##RECEIVER##_##NAME((RECEIVER*) (OBJ)) : ((RECEIVER*) (OBJ))->SPECIAL )

extern Py_LOCAL_SYMBOL uint32_t Py_Truffle_Options;

extern THREAD_LOCAL Py_LOCAL_SYMBOL PyThreadState *tstate_current;

static inline void graalpy_initialize_thread_state_singletons(PyThreadState *tstate) {
    if (tstate == NULL || GraalPyPrivate_Tuple_Empty == NULL ||
                    GraalPyPrivate_Bytes_Empty == NULL ||
                    GraalPyPrivate_InitCharacterSingletons == NULL) {
        return;
    }
    if (tstate->singletons.tuple_empty == NULL) {
        tstate->singletons.tuple_empty = GraalPyPrivate_Tuple_Empty();
    }
    if (tstate->singletons.bytes_empty == NULL) {
        tstate->singletons.bytes_empty = GraalPyPrivate_Bytes_Empty();
    }
    if (tstate->singletons.bytes_characters == NULL || tstate->singletons.unicode_characters == NULL) {
        GraalPyPrivate_InitCharacterSingletons(&tstate->singletons.bytes_characters, &tstate->singletons.unicode_characters);
    }
    if (tstate->singletons.tuple_empty == NULL || tstate->singletons.bytes_empty == NULL ||
                    tstate->singletons.bytes_characters == NULL || tstate->singletons.bytes_characters[0] == NULL ||
                    tstate->singletons.unicode_characters == NULL || tstate->singletons.unicode_characters[0] == NULL) {
        Py_FatalError("failed to initialize GraalPy thread-state singletons");
    }
}

extern Py_LOCAL_SYMBOL int8_t *_graalpy_finalizing;
#define graalpy_finalizing (_graalpy_finalizing != NULL && *_graalpy_finalizing)

Py_LOCAL_SYMBOL void graalpy_dealloc_stack_grow(PyThreadState *tstate);
Py_LOCAL_SYMBOL void graalpy_dealloc_stack_push(PyThreadState *tstate, PyObject *op);
Py_LOCAL_SYMBOL void graalpy_dealloc_stack_pop(PyThreadState *tstate, PyObject *op);

#if (__linux__ && __GNU_LIBRARY__)
#include <stdlib.h>
#include <string.h>
#include <unistd.h>
static void attach_gdb() {
    pid_t my_pid = getpid();
    char* pathname = "/bin/sh";
    char gdbcmd[28] = {'\0'};
    snprintf(gdbcmd, sizeof(gdbcmd) - 1, "gdb -p %u", my_pid);
    char *argv[4];
    argv[0] = pathname;
    argv[1] = "-c";
    argv[2] = gdbcmd;
    argv[3] = NULL;
    if (fork() == 0) {
        execv(pathname, argv);
    } else {
        // give gdb time to attach
        sleep(5);
    }
}
#else
static void attach_gdb() {
    // not supported
}
#endif

Py_LOCAL_SYMBOL size_t GraalPyPrivate_CaptureStacktrace(void **frames, size_t max_depth, size_t skip);
Py_LOCAL_SYMBOL void GraalPyPrivate_PrintCapturedStacktrace(FILE *file, const char *header, void *const *frames, size_t depth);
Py_LOCAL_SYMBOL void GraalPyPrivate_PrintCurrentStacktrace(FILE *file, const char *header, size_t max_depth, size_t skip);
Py_LOCAL_SYMBOL void GraalPyPrivate_LogCapturedStacktrace(int level, const char *prefix, void *const *frames, size_t depth);
Py_LOCAL_SYMBOL void GraalPyPrivate_LogImpl(int level, const char *format, va_list args);

static inline void print_c_stacktrace() {
    GraalPyPrivate_PrintCurrentStacktrace(stderr, "Native stacktrace:\n", 16, 0);
}

/* Flags definitions representing global (debug) options. */
static MUST_INLINE int GraalPyPrivate_Trace_Memory() {
    return Py_Truffle_Options & GRAALPY_TRACE_MEM;
}
static MUST_INLINE int GraalPyPrivate_Log_Info() {
    return Py_Truffle_Options & GRAALPY_LOG_INFO;
}
static MUST_INLINE int GraalPyPrivate_Log_Config() {
    return Py_Truffle_Options & GRAALPY_LOG_CONFIG;
}
static MUST_INLINE int GraalPyPrivate_Log_Fine() {
    return Py_Truffle_Options & GRAALPY_LOG_FINE;
}
static MUST_INLINE int GraalPyPrivate_Log_Finer() {
    return Py_Truffle_Options & GRAALPY_LOG_FINER;
}
static MUST_INLINE int GraalPyPrivate_Log_Finest() {
    return Py_Truffle_Options & GRAALPY_LOG_FINEST;
}
static MUST_INLINE int GraalPyPrivate_Debug_CAPI() {
    return Py_Truffle_Options & GRAALPY_DEBUG_CAPI;
}

static MUST_INLINE int GraalPyPrivate_PythonGC() {
    return Py_Truffle_Options & GRAALPY_PYTHON_GC;
}
static MUST_INLINE int GraalPyPrivate_PoisonNativeMemoryOnFree() {
    return Py_Truffle_Options & GRAALPY_POISON_NATIVE_MEMORY_ON_FREE;
}
static MUST_INLINE int GraalPyPrivate_SampleNativeMemoryAllocSites() {
    return Py_Truffle_Options & GRAALPY_SAMPLE_NATIVE_MEMORY_ALLOC_SITES;
}

static inline void
GraalPyPrivate_Log(int level, const char *format, ...)
{
    if (Py_Truffle_Options & level) {
        va_list args;
        va_start(args, format);
        GraalPyPrivate_LogImpl(level, format, args);
        va_end(args);
    }
}

// export the SizeT arg parse functions, because we use them in contrast to cpython on windows for core modules that we link dynamically
PyAPI_FUNC(int) _PyArg_Parse_SizeT(PyObject *, const char *, ...);
PyAPI_FUNC(int) _PyArg_ParseTuple_SizeT(PyObject *, const char *, ...);
PyAPI_FUNC(int) _PyArg_ParseTupleAndKeywords_SizeT(PyObject *, PyObject *,
                                                  const char *, const char * const *, ...);
PyAPI_FUNC(int) _PyArg_VaParse_SizeT(PyObject *, const char *, va_list);
PyAPI_FUNC(int) _PyArg_VaParseTupleAndKeywords_SizeT(PyObject *, PyObject *,
                                                  const char *, const char * const *, va_list);
PyAPI_FUNC(PyObject *) _Py_VaBuildValue_SizeT(const char *, va_list);


/*
 * alphabetical but: according to CPython's '_PyTypes_Init': first
 * PyBaseObject_Type, then PyType_Type, ...
 */
#define PY_TYPE_OBJECTS \
PY_TRUFFLE_TYPE_WITH_ALLOC(PyBaseObject_Type,    "object",                     &PyType_Type, sizeof(PyObject), PyType_GenericAlloc, object_dealloc, PyObject_Del) \
PY_TRUFFLE_TYPE_EXTERN(PyType_Type,              "type"                        ) \
PY_TRUFFLE_TYPE(PyCFunction_Type,                "builtin_function_or_method", &PyType_Type, sizeof(PyCFunctionObject)) \
PY_TRUFFLE_TYPE(_PyBytesIOBuffer_Type,           "_BytesIOBuffer",             &PyType_Type, 0) \
PY_TRUFFLE_TYPE(_PyExc_BaseException,            "BaseException",              &PyType_Type, sizeof(PyBaseExceptionObject)) \
PY_TRUFFLE_TYPE(_PyExc_Exception,                "Exception",                  &PyType_Type, sizeof(PyBaseExceptionObject)) \
PY_TRUFFLE_TYPE(_PyExc_InterpreterError,         "InterpreterError",           &PyType_Type, sizeof(PyBaseExceptionObject)) \
PY_TRUFFLE_TYPE(_PyExc_InterpreterNotFoundError, "InterpreterNotFoundError",   &_PyExc_InterpreterError, sizeof(PyBaseExceptionObject)) \
PY_TRUFFLE_TYPE(_PyExc_StopIteration,            "StopIteration",              &PyType_Type, sizeof(PyStopIterationObject)) \
PY_TRUFFLE_TYPE(_PyExc_SyntaxError,              "SyntaxError",                &PyType_Type, sizeof(PySyntaxErrorObject)) \
PY_TRUFFLE_TYPE(_PyNamespace_Type,                "SimpleNamespace",           &PyType_Type, sizeof(_PyNamespaceObject)) \
PY_TRUFFLE_TYPE(_PyNone_Type,                    "NoneType",                   &PyType_Type, 0) \
PY_TRUFFLE_TYPE(_PyNotImplemented_Type,          "NotImplementedType",         &PyType_Type, 0) \
PY_TRUFFLE_TYPE(_PyWeakref_CallableProxyType,    "_weakref.CallableProxyType", &PyType_Type, sizeof(PyWeakReference)) \
PY_TRUFFLE_TYPE(_PyWeakref_ProxyType,            "_weakref.ProxyType",         &PyType_Type, sizeof(PyWeakReference)) \
PY_TRUFFLE_TYPE(_PyWeakref_RefType,              "_weakref.ReferenceType",     &PyType_Type, sizeof(PyWeakReference)) \
PY_TRUFFLE_TYPE_LOCAL(Arraytype,                 "array",                      &PyType_Type, sizeof(arrayobject)) \
PY_TRUFFLE_TYPE_LOCAL(mmap_object_type,          "mmap.mmap",                  &PyType_Type, 0) \
PY_TRUFFLE_TYPE(PyArrayIter_Type,                "arrayiterator",              &PyType_Type, sizeof(arrayiterobject)) \
PY_TRUFFLE_TYPE(PyAsyncGen_Type,                 "async_generator",            &PyType_Type, sizeof(PyAsyncGenObject)) \
PY_TRUFFLE_TYPE(_PyAsyncGenASend_Type,           "async_generator_asend",      &PyType_Type, sizeof(PyObject)) \
PY_TRUFFLE_TYPE(_PyAsyncGenAThrow_Type,          "async_generator_athrow",     &PyType_Type, sizeof(PyObject)) \
PY_TRUFFLE_TYPE(_PyAsyncGenWrappedValue_Type,    "async_generator_wrapped_value", &PyType_Type, sizeof(PyObject)) \
PY_TRUFFLE_TYPE_WITH_ITEMSIZE(PyLong_Type,       "int",                        &PyType_Type, offsetof(PyLongObject, long_value.ob_digit), sizeof(PyObject *)) \
PY_TRUFFLE_TYPE(PyBool_Type,                     "bool",                       &PyType_Type, sizeof(struct _longobject)) \
PY_TRUFFLE_TYPE(PyByteArray_Type,                "bytearray",                  &PyType_Type, sizeof(PyByteArrayObject)) \
PY_TRUFFLE_TYPE_WITH_ITEMSIZE(PyBytes_Type,      "bytes",                      &PyType_Type, PyBytesObject_SIZE, sizeof(char)) \
PY_TRUFFLE_TYPE_WITH_ALLOC(PyCapsule_Type,       "PyCapsule",                  &PyType_Type, sizeof(PyCapsule), PyType_GenericAlloc, capsule_dealloc, PyObject_Del) \
PY_TRUFFLE_TYPE(PyCallIter_Type,                 "callable_iterator",          &PyType_Type, sizeof(PyObject)) \
PY_TRUFFLE_TYPE(PyCell_Type,                     "cell",                       &PyType_Type, sizeof(PyCellObject)) \
PY_TRUFFLE_TYPE(PyCMethod_Type,                  "builtin_method",             &PyCFunction_Type, sizeof(PyCFunctionObject)) \
PY_TRUFFLE_TYPE(PyClassMethod_Type,              "classmethod",                &PyType_Type, sizeof(PyObject)) \
PY_TRUFFLE_TYPE(PyClassMethodDescr_Type,         "classmethod_descriptor",     &PyType_Type, sizeof(PyObject)) \
PY_TRUFFLE_TYPE(PyCode_Type,                     "code",                       &PyType_Type, sizeof(PyTypeObject)) \
PY_TRUFFLE_TYPE(PyCmpWrapper_Type,               "KeyWrapper",                 &PyType_Type, sizeof(PyObject)) \
PY_TRUFFLE_TYPE(PyComplex_Type,                  "complex",                    &PyType_Type, sizeof(PyComplexObject)) \
PY_TRUFFLE_TYPE(PyContext_Type,                  "_contextvars.Context",       &PyType_Type, sizeof(PyObject)) \
PY_TRUFFLE_TYPE(PyContextToken_Type,             "Token",                      &PyType_Type, sizeof(PyObject)) \
PY_TRUFFLE_TYPE(PyContextVar_Type,               "ContextVar",                 &PyType_Type, sizeof(PyObject)) \
PY_TRUFFLE_TYPE(_PyCoroWrapper_Type,             "coroutine_wrapper",          &PyType_Type, sizeof(PyObject)) \
PY_TRUFFLE_TYPE_EXTERN(PyDict_Type,              "dict"                        ) \
PY_TRUFFLE_TYPE(PyDictIterItem_Type,             "dict_itemiterator",          &PyType_Type, sizeof(PyObject)) \
PY_TRUFFLE_TYPE(PyDictIterKey_Type,              "dict_keyiterator",           &PyType_Type, sizeof(PyObject)) \
PY_TRUFFLE_TYPE(PyDictIterValue_Type,            "dict_valueiterator",         &PyType_Type, sizeof(PyObject)) \
PY_TRUFFLE_TYPE(PyDictItems_Type,                "dict_items",                 &PyType_Type, sizeof(PyObject)) \
PY_TRUFFLE_TYPE(PyDictKeys_Type,                 "dict_keys",                  &PyType_Type, sizeof(PyObject)) \
PY_TRUFFLE_TYPE(PyDictProxy_Type,                "mappingproxy",               &PyType_Type, sizeof(mappingproxyobject)) \
PY_TRUFFLE_TYPE(PyDictValues_Type,               "dict_values",                &PyType_Type, sizeof(PyObject)) \
PY_TRUFFLE_TYPE(PyEllipsis_Type,                 "ellipsis",                   &PyType_Type, 0) \
PY_TRUFFLE_TYPE(PyFilter_Type,                   "filter",                     &PyType_Type, sizeof(PyObject)) \
PY_TRUFFLE_TYPE(PyFloat_Type,                    "float",                      &PyType_Type, sizeof(PyFloatObject)) \
PY_TRUFFLE_TYPE_WITH_ITEMSIZE(PyFrame_Type,      "frame",                      &PyType_Type, sizeof(PyTypeObject), sizeof(PyObject *)) \
PY_TRUFFLE_TYPE(PyFrozenSet_Type,                "frozenset",                  &PyType_Type, sizeof(PySetObject)) \
PY_TRUFFLE_TYPE(PyFunction_Type,                 "function",                   &PyType_Type, sizeof(PyFunctionObject)) \
PY_TRUFFLE_TYPE(PyGen_Type,                      "generator",                  &PyType_Type, sizeof(PyGenObject)) \
PY_TRUFFLE_TYPE(PyGetSetDescr_Type,              "getset_descriptor",          &PyType_Type, sizeof(PyGetSetDescrObject)) \
PY_TRUFFLE_TYPE(PyInstanceMethod_Type,           "instancemethod",             &PyType_Type, sizeof(PyInstanceMethodObject)) \
PY_TRUFFLE_TYPE_EXTERN(PyList_Type,              "list"                        ) \
PY_TRUFFLE_TYPE(PyMap_Type,                      "map",                        &PyType_Type, sizeof(mapobject)) \
PY_TRUFFLE_TYPE(PyMemberDescr_Type,              "member_descriptor",          &PyType_Type, sizeof(PyMemberDescrObject)) \
PY_TRUFFLE_TYPE_WITH_ITEMSIZE(PyMemoryView_Type, "memoryview",                 &PyType_Type, offsetof(PyMemoryViewObject, ob_array), sizeof(Py_ssize_t)) \
PY_TRUFFLE_TYPE(PyMethod_Type,                   "method",                     &PyType_Type, sizeof(PyMethodObject)) \
PY_TRUFFLE_TYPE(_PyMethodWrapper_Type,           "method-wrapper",             &PyType_Type, sizeof(PyObject)) \
PY_TRUFFLE_TYPE(PyMethodDescr_Type,              "method_descriptor",          &PyType_Type, sizeof(PyMethodDescrObject)) \
PY_TRUFFLE_TYPE_EXTERN(PyModule_Type,            "module"                      ) \
PY_TRUFFLE_TYPE(PyModuleDef_Type,                "moduledef",                  &PyType_Type, sizeof(struct PyModuleDef)) \
PY_TRUFFLE_TYPE(PyODict_Type,                    "OrderedDict",                &PyType_Type, sizeof(PyObject)) \
PY_TRUFFLE_TYPE(PyODictItems_Type,               "odict_items",                &PyType_Type, sizeof(PyObject)) \
PY_TRUFFLE_TYPE(PyODictIter_Type,                "odict_iterator",             &PyType_Type, sizeof(PyObject)) \
PY_TRUFFLE_TYPE(PyODictKeys_Type,                "odict_keys",                 &PyType_Type, sizeof(PyObject)) \
PY_TRUFFLE_TYPE(PyODictValues_Type,              "odict_values",               &PyType_Type, sizeof(PyObject)) \
PY_TRUFFLE_TYPE(PyProperty_Type,                 "property",                   &PyType_Type, sizeof(propertyobject)) \
PY_TRUFFLE_TYPE(PyRange_Type,                    "range",                      &PyType_Type, sizeof(rangeobject)) \
PY_TRUFFLE_TYPE(PySet_Type,                      "set",                        &PyType_Type, sizeof(PySetObject)) \
PY_TRUFFLE_TYPE_EXTERN(PySlice_Type,             "slice"                       ) \
PY_TRUFFLE_TYPE(PyStaticMethod_Type,             "staticmethod",               &PyType_Type, sizeof(PyObject)) \
PY_TRUFFLE_TYPE(PySuper_Type,                    "super",                      &PyType_Type, sizeof(superobject)) \
PY_TRUFFLE_TYPE(PyTraceBack_Type,                "traceback",                  &PyType_Type, sizeof(PyTypeObject)) \
PY_TRUFFLE_TYPE_EXTERN(PyTuple_Type,             "tuple"                       ) \
PY_TRUFFLE_TYPE_GENERIC(PyUnicode_Type,          "str",                        &PyType_Type, sizeof(PyUnicodeObject), 0, NULL, unicode_dealloc, PyObject_Del, 0) \
/* NOTE: we use the same Python type (namely 'PBuiltinFunction') for 'wrapper_descriptor' as for 'method_descriptor'; so the flags must be the same! */ \
PY_TRUFFLE_TYPE(PyWrapperDescr_Type,              "wrapper_descriptor",        &PyType_Type, sizeof(PyWrapperDescrObject)) \
PY_TRUFFLE_TYPE(PyZip_Type,                      "zip",                        &PyType_Type, sizeof(zipobject)) \
PY_TRUFFLE_TYPE(PyReversed_Type,                 "reversed",                   &PyType_Type, sizeof(PyObject)) \
PY_TRUFFLE_TYPE_LOCAL(cycle_type,                "cycle",                      &PyType_Type, sizeof(PyObject)) \
PY_TRUFFLE_TYPE(PySeqIter_Type,                  "iterator",                   &PyType_Type, sizeof(PyObject)) \
PY_TRUFFLE_TYPE(PyEnum_Type,                     "enumerate",                  &PyType_Type, sizeof(PyObject)) \
PY_TRUFFLE_TYPE(PyCoro_Type,                     "coroutine",                  &PyType_Type, sizeof(PyCoroObject)) \
PY_TRUFFLE_TYPE(Py_GenericAliasType,             "types.GenericAlias", 		   &PyType_Type, sizeof(PyObject)) \
/* PyPickleBufferObject (PyObject_HEAD + Py_buffer + PyObject*) is defined within Objects/picklebufobject.c, so its not exposed. */ \
PY_TRUFFLE_TYPE(PyPickleBuffer_Type,             "_pickle.PickleBuffer",       &PyType_Type, sizeof(PyPickleBufferObject)) \
/* GraalPy has no corresponding Python object types for these CPython implementation details. */ \
PY_TRUFFLE_TYPE_UNIMPLEMENTED(_PyAIterWrapper_Type) \
PY_TRUFFLE_TYPE_UNIMPLEMENTED(_PyHamt_ArrayNode_Type) \
PY_TRUFFLE_TYPE_UNIMPLEMENTED(_PyHamt_BitmapNode_Type) \
PY_TRUFFLE_TYPE_UNIMPLEMENTED(_PyHamt_CollisionNode_Type) \
PY_TRUFFLE_TYPE_UNIMPLEMENTED(_PyHamt_Type) \
PY_TRUFFLE_TYPE_UNIMPLEMENTED(_PyHamtItems_Type) \
PY_TRUFFLE_TYPE_UNIMPLEMENTED(_PyHamtKeys_Type) \
PY_TRUFFLE_TYPE_UNIMPLEMENTED(_PyHamtValues_Type) \
PY_TRUFFLE_TYPE_UNIMPLEMENTED(_PyInterpreterID_Type) \
PY_TRUFFLE_TYPE_UNIMPLEMENTED(_PyManagedBuffer_Type) \
PY_TRUFFLE_TYPE_UNIMPLEMENTED(PyNullImporter_Type) \
PY_TRUFFLE_TYPE_UNIMPLEMENTED(PySortWrapper_Type) \
PY_TRUFFLE_TYPE_UNIMPLEMENTED(PyStdPrinter_Type) \
PY_TRUFFLE_TYPE_UNIMPLEMENTED(PySTEntry_Type) \
/* GraalPy represents these using shared iterator types rather than distinct Python types. */ \
PY_TRUFFLE_TYPE_UNIMPLEMENTED(PyByteArrayIter_Type) \
PY_TRUFFLE_TYPE_UNIMPLEMENTED(PyBytesIter_Type) \
PY_TRUFFLE_TYPE_UNIMPLEMENTED(PyDictRevIterItem_Type) \
PY_TRUFFLE_TYPE_UNIMPLEMENTED(PyDictRevIterKey_Type) \
PY_TRUFFLE_TYPE_UNIMPLEMENTED(PyDictRevIterValue_Type) \
PY_TRUFFLE_TYPE_UNIMPLEMENTED(PyListIter_Type) \
PY_TRUFFLE_TYPE_UNIMPLEMENTED(PyListRevIter_Type) \
PY_TRUFFLE_TYPE_UNIMPLEMENTED(PyLongRangeIter_Type) \
PY_TRUFFLE_TYPE_UNIMPLEMENTED(PyRangeIter_Type) \
PY_TRUFFLE_TYPE_UNIMPLEMENTED(PySetIter_Type) \
PY_TRUFFLE_TYPE_UNIMPLEMENTED(PyTupleIter_Type) \
PY_TRUFFLE_TYPE_UNIMPLEMENTED(PyUnicodeIter_Type) \


#define PY_TRUFFLE_TYPE_WITH_ALLOC(GLOBAL_NAME, __TYPE_NAME__, __SUPER_TYPE__, __SIZE__, __ALLOC__, __DEALLOC__, __FREE__) PY_TRUFFLE_TYPE_GENERIC(GLOBAL_NAME, __TYPE_NAME__, __SUPER_TYPE__, __SIZE__, 0, __ALLOC__, __DEALLOC__, __FREE__, 0)
#define PY_TRUFFLE_TYPE(GLOBAL_NAME, __TYPE_NAME__, __SUPER_TYPE__, __SIZE__) PY_TRUFFLE_TYPE_GENERIC(GLOBAL_NAME, __TYPE_NAME__, __SUPER_TYPE__, __SIZE__, 0, 0, 0, 0, 0)
#define PY_TRUFFLE_TYPE_LOCAL(GLOBAL_NAME, __TYPE_NAME__, __SUPER_TYPE__, __SIZE__) PY_TRUFFLE_TYPE_GENERIC(GLOBAL_NAME, __TYPE_NAME__, __SUPER_TYPE__, __SIZE__, 0, 0, 0, 0, 0)
#define PY_TRUFFLE_TYPE_WITH_ITEMSIZE(GLOBAL_NAME, __TYPE_NAME__, __SUPER_TYPE__, __SIZE__, __ITEMSIZE__) PY_TRUFFLE_TYPE_GENERIC(GLOBAL_NAME, __TYPE_NAME__, __SUPER_TYPE__, __SIZE__, __ITEMSIZE__, 0, 0, 0, 0)


#define PY_EXCEPTIONS \
EXCEPTION(ArithmeticError) \
EXCEPTION(AssertionError) \
EXCEPTION(AttributeError) \
EXCEPTION(BaseException) \
EXCEPTION(BaseExceptionGroup) \
EXCEPTION(BlockingIOError) \
EXCEPTION(BrokenPipeError) \
EXCEPTION(BufferError) \
EXCEPTION(BytesWarning) \
EXCEPTION(ChildProcessError) \
EXCEPTION(ConnectionAbortedError) \
EXCEPTION(ConnectionError) \
EXCEPTION(ConnectionRefusedError) \
EXCEPTION(ConnectionResetError) \
EXCEPTION(DeprecationWarning) \
EXCEPTION(EncodingWarning) \
EXCEPTION(EnvironmentError) \
EXCEPTION(EOFError) \
EXCEPTION(Exception) \
EXCEPTION(FileExistsError) \
EXCEPTION(FileNotFoundError) \
EXCEPTION(FloatingPointError) \
EXCEPTION(FutureWarning) \
EXCEPTION(GeneratorExit) \
EXCEPTION(ImportError) \
EXCEPTION(ImportWarning) \
EXCEPTION(IndentationError) \
EXCEPTION(IndexError) \
EXCEPTION(InterpreterError) \
EXCEPTION(InterpreterNotFoundError) \
EXCEPTION(InterruptedError) \
EXCEPTION(IOError) \
EXCEPTION(IsADirectoryError) \
EXCEPTION(KeyboardInterrupt) \
EXCEPTION(KeyError) \
EXCEPTION(LookupError) \
EXCEPTION(MemoryError) \
EXCEPTION(ModuleNotFoundError) \
EXCEPTION(NameError) \
EXCEPTION(NotADirectoryError) \
EXCEPTION(NotImplementedError) \
EXCEPTION(NotShareableError) \
EXCEPTION(OSError) \
EXCEPTION(OverflowError) \
EXCEPTION(PendingDeprecationWarning) \
EXCEPTION(PermissionError) \
EXCEPTION(ProcessLookupError) \
EXCEPTION(PythonFinalizationError) \
EXCEPTION(RecursionError) \
EXCEPTION(ReferenceError) \
EXCEPTION(ResourceWarning) \
EXCEPTION(RuntimeError) \
EXCEPTION(RuntimeWarning) \
EXCEPTION(StopAsyncIteration) \
EXCEPTION(StopIteration) \
EXCEPTION(SyntaxError) \
EXCEPTION(SyntaxWarning) \
EXCEPTION(SystemError) \
EXCEPTION(SystemExit) \
EXCEPTION(TabError) \
EXCEPTION(TimeoutError) \
EXCEPTION(TypeError) \
EXCEPTION(UnboundLocalError) \
EXCEPTION(UnicodeDecodeError) \
EXCEPTION(UnicodeEncodeError) \
EXCEPTION(UnicodeError) \
EXCEPTION(UnicodeTranslateError) \
EXCEPTION(UnicodeWarning) \
EXCEPTION(UserWarning) \
EXCEPTION(ValueError) \
EXCEPTION(Warning) \
EXCEPTION(ZeroDivisionError) \

#endif // CAPI_H
