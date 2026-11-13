# Implementation Details

## Python Global Thread State

In CPython, each stack frame is allocated on the heap, and there's a global
thread state holding on to the chain of currently handled exceptions (e.g. if
you're nested inside `except:` blocks) as well as the currently flying exception
(e.g. we're just unwinding the stack).

In PyPy, this is done via their virtualizable frames and a global reference to
the current top frame. Each frame also has a "virtual reference" to its parent
frame, so code can just "force" these references to make the stack reachable if
necessary.

Unfortunately, the elegant solution of "virtual references" doesn't work for us,
mostly because we're not a tracing JIT: we want the reference to be "virtual"
even when there are multiple compilation units. With PyPy's solution, this also
isn't the case, but it only hurts them for nested loops when large stacks must
be forced to the heap.

In Graal Python, the implementation is thus a bit more involved. Here's how it
works.

### The PFrame.Reference

A `PFrame.Reference` is created when entering a Python function. By default it
only holds on to another reference, that of the Python caller. If there are
non-Python frames between the newly entered frame and the last Python frame,
those are ignored - our linked list only connects Python frames. The entry point
into the interpreter has a `PFrame.Reference` with no caller.

#### ExecutionContext.CallContext and ExecutionContext.CalleeContext

If we're only calling between Python, we pass our `PFrame.Reference` as implicit
argument to any callees. On entry, they will create their own `PFrame.Reference`
as the next link in this backwards-connected linked-list. As an optimization, we
use assumptions both on the calling node as well as on the callee root node to
avoid passing the reference (in the caller) and linking it (on the callee
side). This assumption is invalidated the first time the reference is actually
needed. But even then, often the `PFrame.Reference` doesn't hold on to anything
else, because it was only used for traversal, so this is pretty cheap even in
the not inlined case.

When an event forces the frame to materialize on the heap, the reference is
filled. This is usually only the case when someone uses `sys._getframe` or
accesses the traceback of an exception. If the stack is still live, we walk the
stack and insert the "calling node" and create a "PyFrame" object that mirrors
the locals in the Truffle frame. But we need to be able to do this also for
frames that are no longer live, e.g. when an exception was a few frames up. To
ensure this, we set a boolean flag on `PFrame.Reference` to mark it as "escaped"
when it is attached to an exception (or anything else), but not accessed,
yet. Whenever a Python call returns and its `PFrame.Reference` was marked such,
the "PyFrame" is also filled in by copying from the VirtualFrame. This way, the
stack is lazily forced to the heap as we return from functions. If we're lucky
and it is never actually accessed *and* the calls are all inlined, those fill-in
operations can be escape-analyzed away.

To implement all this, we use the ExecutionContext.CallContext and
ExecutionContext.CalleeContext classes. These also use profiling information to
eagerly fill in frame information if the callees actually access the stack, for
example, so that no further stack walks need to take place.

#### ExecutionContext.IndirectCallContext and ExecutionContext.IndirectCalleeContext

If we're mixing Python frames with non-Python frames, or if we are making calls
to methods and cannot pass the Truffle frame, we need to store the last
`PFrame.Reference` on the context so that, if we ever return back into a Python
function, it can properly link to the last frame. However, this is potentially
expensive, because it means storing a linked list of frames on the context. So
instead, we do it only lazily. When an "indirect" Python callee needs its
caller, it initially walks the stack to find it. But it will also tell the last
Python node that made a call to a "foreign" callee that it will have to store
its `PFrame.Reference` globally in the future for it to be available later.

### The current PException

Now that we have a mechanism to lazily make available only as much frame state
as needed, we use the same mechanism to also pass the currently handled
exception. Unlike CPython we do not use a stack of currently handled exceptions,
instead we utilize the call stack of Java by always passing the current exception
and holding on to the last (if any) in a local variable.

## Patching of Packages

Some PyPI packages contain code that is not compatible with GraalPy.
To overcome this limitation and support such packages, GraalPy contains
patches for some popular packages. The patches are applied to packages
installed via `pip`. This is achieved by patching `pip` code.

The patches are regular POSIX `patch` command compatible diffs located in
`lib-graalpython/patches`. The directory has a `README.md` file describing
how the patches are applied.

## Operating System Backends

GraalPy exposes operating system functionality through a common POSIX-support abstraction with native and Java implementations.
The native implementation is provided by the `python-libposix` shim.
On Windows, the shim translates between CRT file descriptors, Win32 handles, and Winsock sockets, and implements or emulates Windows equivalents for operations such as `stat`, `rename`, `replace`, pipes, `select`, `mmap`, process handling, and semaphores.
Windows modules and platform-specific builtins include `nt`, `msvcrt`, `_winapi`, and `_overlapped`.

### Native Strings and Filesystem Paths

Filesystem paths are kept separate from ordinary native C strings because they have different encoding contracts on Windows.
Paths are passed to Windows as UTF-16 wide strings, while interfaces such as networking, environment handling on non-Windows platforms, and command or argument APIs may require narrow, NUL-terminated byte strings.

### Windows Error Handling

Windows has three relevant thread-local error channels:

- `errno` for CRT and POSIX-style APIs
- `GetLastError()` for Win32 APIs
- `WSAGetLastError()` for Winsock APIs

Native wrappers capture all three immediately after a failing call and record which channel is authoritative.
When GraalPy turns a native failure into a Python `OSError`, the Java POSIX error bridge checks the captured source.
CRT failures retain `errno`; Win32 and Winsock failures are mapped to their closest POSIX error numbers, while the original Windows value is retained as `OSError.winerror`.
This follows CPython's general `winerror`-to-`errno` model and includes compatibility-specific mappings, such as treating `WSAEWOULDBLOCK` from a non-blocking Winsock connect as `EINPROGRESS`, and the "too many posts" error from `ReleaseSemaphore` as `EOVERFLOW`.

Unlike CPython, which performs much of this flow directly within its C runtime and exception helpers, GraalPy must explicitly preserve error state across a C-to-Java boundary before constructing the Python exception.
The mapping is intentionally explicit and currently covers the Windows errors used by the backend; unknown Win32 errors retain their numeric value rather than receiving a broader fallback mapping.

### Windows Descriptor Model

Windows sockets are not CRT file descriptors.
The backend maps GraalPy-visible integer file descriptors to native `SOCKET` values backed by placeholder CRT descriptors.
Python code therefore retains a unified file-descriptor model while native operations dispatch to either CRT file APIs or Winsock APIs.
The mapping also centralizes socket closing, blocking mode, inheritance, and handle lookup.

The backend provides a Windows-compatible `mmap` implementation and keeps `os.replace` separate from `os.rename`, since Windows distinguishes their behavior more strictly.
CRT descriptors are opened or normalized in binary mode where Python expects byte-exact I/O, preventing CRT newline translation from changing data written to pipes, files, or standard streams.

## The GIL

We always run with a GIL, because C extensions in CPython expect to do so and
are usually not written to be reentrant. The reason to always have the GIL
enabled is that when using Python, another polyglot language or the Java host
interop can be available in the same context, and we cannot know if someone
may be using that to start additional threads that
could call back into Python. This could legitimately happen in C extensions when
the C extension authors use knowledge of how CPython works to do something
GIL-less in a C thread that is fine to do on CPython's data structures, but not
for ours.

Suppose we were running GIL-less until a second thread appears. There is now two
options: the second thread immediately takes the GIL, but both threads might be
executing in parallel for a little while before the first thread gets to the
next safepoint where they try to release and re-acquire the GIL. Option two is
that we block the second thread on some other semaphore until the first thread
has acquired the GIL. This scenario may deadlock if the first thread is
suspended in a blocking syscall. This could be a legitimate use case when
e.g. one thread is supposed to block on a `select` call that the other thread
would unblock by operating on the selected resource. Now the second thread
cannot start to run because it is waiting for the first thread to acquire the
GIL. To get around this potential deadlock, we would have to "remember" around
blocking calls that the first thread would have released the GIL before and
re-acquired it after that point. Since this is equivalent to just releasing and
re-acquiring the GIL, we might as well always do that.

The implication of this is that we may have to acquire and release the GIL
around all library messages that may be invoked without already holding the
GIL. The pattern here is, around every one of those messages:

```
@ExportMessage xxx(..., @Cached GilNode gil) {
    boolean mustRelease = gil.acquire();
    try {
        ...
    } finally {
        gil.release(mustRelease);
    }
}
```

The `GilNode` when used in this pattern ensures that we only release the GIL if
we acquired it before. The `GilNode` internally uses profiles to ensure that if
we are always running single threaded or always own the GIL already when we get
to a specific message we never emit a boundary call to lock and unlock the
GIL. This implies that we may deopt in some places if, after compiling some
code, we later start a second thread.

## Threading

As explained above, we use a GIL to prevent parallel execution of Python code. A
timer is running the interrupts threads periodically to relinquish the GIL and
give other threads a chance to run. This preemption is prohibited in most C
extension code, however, since the assumption in C extensions written for
CPython is that the GIL will not be relinquished while executing the C code and
many C extensions are not written to reentrant.

So, commonly at any given time there is only one Graal Python thread executing
and all the other threads are waiting to acquire the GIL. If the Python
interpreter shuts down, there are two sets of threads we need to deal with:
"well-behaved" threads created using the `threading` module are interrupted and
joined using the `threading` module's `shutdown` function. Daemon threads or
threads created using the internal Python `_thread` module cannot be joined in
this way. For those threads, we invalidate their `PythonThreadState` (a
thread-local data structure) and use the Java `Thread#interrupt` method to
interrupt their waiting on the GIL. This exception is handled by checking if the
thread state has been invalidated and if so, just exit the thread gracefully.

For embedders, it may be important to be able to interrupt Python threads by
other means. We use the TruffleSafepoint mechanism to mark our threads waiting
to acquire the GIL as blocked for the purpose of safepoints. The Truffle
safepoint action mechanism can thus be used to kill threads waiting on the GIL.

## C Extensions and Memory Management

### High-level

C extensions use reference counting, while managed Python objects use Java's tracing garbage collector
(GC). GraalPy combines both schemes. Native code maintains reference counts through `Py_INCREF`,
`Py_DECREF`, and their variants. Managed references are not counted individually; a baseline of
`PythonObject.MANAGED_REFCNT` (currently 10) represents managed ownership in the native reference count.
Immortal objects use the separate `IMMORTAL_REFCNT` sentinel.

A managed object exposed to C usually has a **native companion** containing the fields that native code
accesses directly. Ordinary native ownership keeps both the companion and its managed referent alive.
GraalPy supports two companion backends: an off-heap stub with a handle-table lookup, and a pinned Java
object whose address is exposed to native code. Objects allocated by extensions themselves continue to
use native memory with managed wrappers under either backend.

Address stability, allocation lifetime, and referent reachability are separate concerns. Pinning
prevents an object from moving; it does not make the object reachable. Similarly, a weak Java referent
can be collected while its native companion is still allocated and awaiting cleanup.

### Details

#### Memory Layouts

The following diagrams show the two companion backends and the native-object wrappers shared by
both. `-->` denotes a strong Java reference, `~~>` a weak Java reference, and `==>` a raw native
pointer. `<-->` represents links in the doubly linked root list. Repeated labels such as `[O]` name
the same object; raw pointers and integer indices do not establish Java GC roots. Field positions
are schematic, rather than byte offsets.

**Handle-table backend**

The diagram includes an installed `StubReference`. A table slot can instead root `[O]` directly,
with no `[R]` attached yet. Native-to-managed lookup follows `[C].handle_table_index` to `lookup[i]`,
then resolves the managed object.

```text
Managed heap                                        Native heap
+------------------------------------------+        +----------------------------------------+
| PythonObject [O]                         |        | PyGC_Head (GC types only)              |
| nativePointer                            |=======>| GraalPyObject / ... [C]                |
| nativeCompanion --> [R]                  |        |   ob_refcnt                            |
+------------------------------------------+        |   ob_type                              |
                                                    |   handle_table_index = i               |
                                                    +----------------------------------------+
+------------------------------------------+
| StubReference [R]                        |
| pointer ==> [C]                          |
| handleTableIndex = i                     |
| gc                                       |
| weak referent ~~> [O]                    |
| strongReference --> [O] (while rooted)   |
+------------------------------------------+
+------------------------------------------+
| HandleTableContext                       |
| lookup[i] --> [R] (or directly [O])      |
| freeStack, shadowTable                   |
| referenceQueue (collected references)    |
+------------------------------------------+

Native objects (shared wrapper machinery):
+------------------------------------------+        +----------------------------------------+
| PythonAbstractNativeObject [W]           |        | struct PyObject [N]                    |
| ref --> [NR]                             |        | ob_refcnt                              |
+------------------------------------------+        | ob_type                                |
                                                    | extension-defined fields               |
                                                    +----------------------------------------+
+------------------------------------------+
| NativeObjectReference [NR]               |
| pointer ==> [N]                          |
| weak referent ~~> [W]                    |
+------------------------------------------+
HandleContext.nativeLookup[address of N] --> [NR]
```

**Pinned backend**

All boxes in the upper part are Java heap objects. The native pointer addresses the C projection
inside `[C]`, not a separate off-heap companion. The diagram shows `[C]` linked into the root list
because native ownership requires it. In `GC_WEAK`, `managedObject` holds a weak reference to `[O]`,
while `[C]` remains on the root list for outstanding native references. In `MANAGED_ONLY`, `[C]` is
unlinked from that list.

```text
Managed heap (Native Image)
+------------------------------------------+        +----------------------------------------+
| PythonObject [O]                         |        | PinnedGraalPyObject [C]                |
| nativeCompanion                          |------->| managedObject --> [O]                  |
| nativePointer ==> tag(&[C].obRefcnt)     |        | next / prev <--> [H] / neighbors       |
+------------------------------------------+        | gcNext / gcPrev                        |
                                                    | obRefcnt / obType                      |
                                                    | handleTableIndex (unused)              |
                                                    | (C projection begins at obRefcnt)      |
                                                    +----------------------------------------+
+------------------------------------------+
| PinnedHandleContext                      |
| keepAliveListHead --> [H]                |
+------------------------------------------+
+------------------------------------------+
| PinnedGraalPyObject [H] (list sentinel)  |
| next / prev <--> [C] / other companions  |
+------------------------------------------+

Managed heap                                        Native heap
Native objects (shared wrapper machinery):
+------------------------------------------+        +----------------------------------------+
| PythonAbstractNativeObject [W]           |        | struct PyObject [N]                    |
| ref --> [NR]                             |        | ob_refcnt                              |
+------------------------------------------+        | ob_type                                |
                                                    | extension-defined fields               |
                                                    +----------------------------------------+
+------------------------------------------+
| NativeObjectReference [NR]               |
| pointer ==> [N]                          |
| weak referent ~~> [W]                    |
+------------------------------------------+
HandleContext.nativeLookup[address of N] --> [NR]
```

#### Managed Objects

Managed objects are implemented in Java, whether created by Python code or by an upcall from a C API
such as `PyList_New`. If an object never crosses a native boundary, Java GC handles it normally.
When native code needs a pointer to a managed object:

1. Primitive representations such as `TruffleString`, Java integers, and Java doubles may first be
   promoted to a `PythonAbstractObject`, for example `PString`, `PInt`, or `PFloat`. Representable
   integers and floats can also use tagged immediate values without allocating a companion.
2. `CreateNativeCompanionNode` selects the backend's creation node. The companion stores fields such
   as `ob_refcnt` and `ob_type`, with specialized layouts for variable-sized objects, floats, and
   Unicode. Objects participating in native cycle collection also have a `PyGC_Head` projection.
3. `PythonObject.nativePointer` records the pointer so subsequent transitions reuse an attached
   companion and preserve pointer identity while native references exist. The high bit marks
   companion pointers; C API accessors remove the tag before accessing their projected fields.

`PythonObject` has one object-valued `nativeCompanion` field in addition to `nativePointer`. It holds
either a `PythonObjectReference` for off-heap storage or a `PinnedGraalPyObject` for pinned storage.
These representations do not require separate fields on every managed object.

##### Backend Selection and Context State

`NativeCompanions` is the facade for companion allocation, lookup, rooting, and cleanup. Its
`HandleTableNativeCompanions` and `PinnedNativeCompanions` implementations own their storage-specific
operations. Creation nodes and ownership-update nodes have corresponding backend implementations,
which own their cached child nodes and profiles. `UpdateNativeOwnershipNode` is an inlined-only node
for updates where the managed object is available; `UpdateNativeCompanionOwnershipNode` handles
updates through a companion pointer.

`NativeImagePinningSupport` encapsulates the Native Image pinning API and selects the singleton backend.
`USE_PINNED_NATIVE_COMPANIONS` is computed at image build time by querying
`PinnedObjectSupport.supportsPinnedAllocation()`. The JVM and images whose GC does not support pinned
allocation use the handle table. Being in Native Image alone is insufficient to select pinning.
The selection is constant during execution, allowing partial evaluation to eliminate backend dispatch.
The facade and backend-selection classes are initialized during image building, avoiding runtime
class-initialization checks when accessing the backend.

The common `CApiTransitions.HandleContext` has two final backend subclasses. `HandleTableContext` owns
its lookup array, free-index stack, and optional diagnostic shadow table. `PinnedHandleContext` owns
the pinned-companion root list. Inheritance keeps table lookups direct without an additional context
state object. The base context retains shared facilities such as `nativeLookup`, `nativeTypeLookup`,
and the reference queue for actual native allocations and full replacement structures.

##### Handle-table Companions

`HandleTableNativeCompanions` allocates off-heap `GraalPyObject` structures and related layouts through
`AllocateNativeObjectStubNode`. A companion contains a `handle_table_index` identifying a slot in the
context's lookup array. Native-to-managed conversion reads this index and resolves the table entry.
Index zero is reserved for unregistered or retired handles.

A table slot contains either the managed object directly or a `StubReference`, a backend-specific
subclass of `PythonObjectReference`. The latter is a Java `WeakReference` registered with the context's
reference queue, with an optional `strongReference` used while native ownership requires a root.
The managed object's `nativeCompanion` field holds this reference when one has been installed.

When a weak referent is collected, queue processing removes its table entry and subtracts
`MANAGED_REFCNT` from the stub's reference count. A zero result permits deallocation. A mixed cycle can
leave native references outstanding: in that case, cleanup sets the stub's index to zero before the
slot is reused and removes the stub from native GC lists. The remaining native references eventually
release the allocation.

A cleared weak referent therefore does not imply freed native storage. The table backend's
`isFreed()` diagnostic checks handle registration rather than treating a null Java referent as proof
of a freed stub. Resolving a companion into a usable managed object is a separate operation: collected
referents are tolerated on designated GC paths and rejected where a live object is required.

##### Pinned Companions

`PinnedNativeCompanions` allocates specialized `PinnedGraalPyObject` instances in the Java heap using
Native Image's pinned-allocation support. Native code accesses a C-compatible projection within the
object, and native-to-managed conversion recovers the companion from its address and reads its
referent. No handle-table entry is needed; the projected handle-index slot remains part of the layout
contract for compatibility.

A doubly linked list rooted in `PinnedHandleContext` keeps companions alive while native ownership
requires it. A companion normally holds its managed referent strongly. Cycle collection can replace
that reference with a weak reference while keeping the companion itself rooted for outstanding native
pointers. When only managed ownership remains, the backend removes the context root. The managed
object can still keep its companion alive through `nativeCompanion`; otherwise Java GC reclaims it.
Before a companion is unrooted, it must be removed from native GC lists, which contain raw addresses
that Java GC cannot update or treat as roots.

`CApiNativeImageFeature` registers the specialized layouts and preserves fields accessed from C. It
verifies their final Native Image field offsets in `beforeCompilation`, using the shared projection
contract in `PinnedGraalPyObject`. C API initialization additionally checks the loaded native
library's structure sizes and field offsets against that contract. Layout mismatches fail early
rather than allowing native code to access incorrect Java fields.

##### Ownership States and Operations

`NativeCompanions.Ownership` names four states. These are derived from reference counts and roots;
there is no additional per-object enum field.

| State | Meaning |
| --- | --- |
| `MANAGED_ONLY` | Managed reachability owns the object; the companion needs no native ownership root. |
| `NATIVE_OWNED` | Native references require roots for both the companion and its managed referent. |
| `GC_WEAK` | Native cycle collection has weakened the referent, while outstanding native references still require the companion to survive. |
| `IMMORTAL` | The object remains rooted until context teardown and ignores ordinary ownership updates. |

Operations describe why ownership changes, independently of the resulting reference count:

1. `REFCOUNT_CHANGED` synchronizes roots with native ownership while preserving companion identity.
   Acquiring a native reference can restore a strong referent; dropping the last native reference
   returns liveness to managed GC.
2. `RETURN_TO_MANAGED` transfers a C return value's reference to the interpreter. If no native owner
   remains, the table backend can detach and free an eligible stub. The pinned backend removes its
   root and leaves reclamation to Java GC. Storage shared with a managed Unicode view must remain alive.
3. `WEAKEN_FOR_GC` breaks a mixed cycle after its native references have been replicated into Java.
   The caller first clears the companion's native GC links. Weakening must preserve allocations
   required by outstanding native references and must not mutate the GC list being traversed.

Pinning does not eliminate off-heap replacement structures for managed classes and native subtypes.
Those objects require full C layouts rather than small companions, and continue to use untagged
pointers, `PythonObjectReference` lifetime machinery, and the common native lookup facilities on both
backends.

##### Unicode Objects

Managed strings exposed to C use a `GraalPyUnicodeObject` companion. `PyUnicode_New` creates an
unmaterialized `PString` and allocates writable native character data immediately. In contrast, an
existing materialized managed string gets native character data lazily when the C API requests it.
The companion also caches a UTF-8 buffer when conversion requires one.

The physical storage depends on the backend:

1. The table backend supports compact allocations, where character data follows the structure, and
   non-compact allocations, where `data` points to a separate off-heap buffer. `PyUnicode_New` uses
   the compact layout; lazily filled managed strings use non-compact storage.
2. The pinned backend stores character and UTF-8 bytes in pinned `long[]` arrays, retaining their
   owners in the companion. If Native Image rejects a large pinned array, it falls back to an
   off-heap allocation registered for reference-queue cleanup. Tagged Unicode accessors use the
   companion's `data` field even when the object is logically compact; the bytes need not follow
   the Java object in memory.

A materialized `TruffleString` can outlive the original `PString` and its companion. A raw character
address cannot keep that storage alive. `StringMaterializeNode` therefore either copies the data or
passes a `NativeUnicodeData` interop pointer object that retains its buffer owner to TruffleString.
`NativeCompanions.getUnicodeDataOwner()` and `prepareUnicodeDataView()` implement the lifetime policy:

1. A view of a pinned data array retains that array directly, allowing it to survive independently
   of the original string and companion.
2. Off-heap data is copied into managed storage. Retaining its owning `PString` cannot prevent
   context shutdown from freeing the native buffer, while the TruffleString may survive in a shared
   AST. This applies to table allocations and the pinned backend's off-heap fallback.

Returning to managed code or dropping a native reference must preserve this ownership chain. It is
insufficient for the original `PString` to be alive only while materialization reads its data.

#### Native Objects

Objects allocated by extensions, for example using `PyObject_GC_New`, retain their actual C layouts
and native addresses. If such an object is never exposed to managed code, ordinary reference counting
and native cycle collection handle its lifetime.

When it crosses into managed code, `CApiTransitions.createAbstractNativeObject` creates a
`PythonAbstractNativeObject` mirror, adds `MANAGED_REFCNT` to the native reference count, and registers
a `NativeObjectReference` in `HandleContext.nativeLookup`, keyed by the native address. Subsequent
transitions reuse a live mirror. The reference is weak, allowing the Java mirror to be collected even
while the C allocation has native owners; a later transition can recreate the mirror.

When the mirror is collected, reference-queue processing removes its lookup entry and subtracts
`MANAGED_REFCNT`. If that reaches zero, native destruction releases the object and its owned
references. Otherwise, the C allocation survives until its remaining native references disappear.
This mechanism is shared by both companion backends; pinned companions do not replace extension
objects with Java allocations.

##### Memory Pressure

A small managed wrapper can own a large off-heap allocation without creating enough Java heap
pressure to trigger collection. GraalPy accounts for memory allocated through the Python allocator
APIs, including allocation-size headers used to account for frees. Native-memory thresholds are
controlled by `InitialNativeMemory` and `MaxNativeMemory`; exceeding the current barrier triggers Java
GC and reference-queue cleanup.

Extensions can allocate outside these APIs, so a background task also watches process RSS (see the
`BackgroundGCTask*` context options). If RSS grows quickly while native-object weak references are
being created, it requests more frequent collections. GPU memory needs additional measures: for
example, the PyTorch compatibility patch retries an allocation after forcing GC when a CUDA
allocation fails.

Reference-queue cleanup runs with the GIL and an initialized native thread state because releasing
native objects can re-enter the C API. A coordinator mediates between the queue watcher and polling
at C API transitions. Polling at transitions also prevents native cleanup from falling behind a high
allocation rate. Native cycle collection temporarily disables queue polling so cleanup cannot mutate
the GC lists while they are being processed.

#### Weak References

The Java weak references used for native lifetime bookkeeping are distinct from Python `weakref`
objects. Python weak references to native objects refer to their managed mirrors.
`HandleContext.nativeWeakRef` additionally tracks the native referents for shutdown cleanup;
`PyObject_ClearWeakRefs` removes them from that tracking. Teardown must respect remaining native
owners and run required cleanup while the C API is still available.

### Cycle GC

GraalPy adapts CPython's cyclic collector for native objects and managed companions tracked by native
GC. Java GC handles the managed heap. Two properties prevent either collector from solving mixed
cycles alone:

1. Native objects referenced from managed code carry a `MANAGED_REFCNT` contribution until wrapper
   cleanup runs, so their reference counts do not directly reveal Java reachability.
2. Native `tp_traverse` cannot enumerate ordinary Java references inside managed objects as counted
   C references.

The collector makes mixed cycles visible to Java before weakening their native-to-managed roots:

1. Native traversal identifies candidate cycles and uses `tp_traverse` to replicate native outgoing
   references in `PythonAbstractNativeObject.replicatedNativeReferences`. It creates managed mirrors
   where needed, adding their managed reference-count contributions.
2. A second reachability pass uses the updated counts and follows native roots through native
   intermediates. Managed objects reachable from those roots must remain strongly rooted.
3. The collector clears the native GC links of the remaining weak candidates and applies
   `WEAKEN_FOR_GC`. The pinned backend preserves roots for companions with outstanding native
   references while weakening their referents; the table backend likewise keeps the stubs allocated
   while weakening the table references. If replication fails, candidates must not be weakened.
4. Java GC can now collect an otherwise unreachable mixed graph. Queue processing drops managed
   reference-count contributions from native allocations, and native destruction releases outgoing
   references. Pinned companions lose their native roots as those native owners release them and
   are reclaimed by Java GC when no managed owner remains.

For example, consider a managed list referring to a native object that refers back to the list. After
replication, the native object's Java mirror also refers to the list, so Java GC can see the whole
cycle. The list's native root can then be weakened. If the graph is unreachable, the mirror dies;
queue processing drops its managed reference count and native destruction releases the reference to
the list's companion. The table backend frees the stub once all reference-count contributions are
gone. The pinned backend unroots the companion once only managed ownership remains.

If managed code still reaches the graph, it remains usable. A new native owner restores strong
rooting through the ordinary ownership-update operation. A later native GC pass can weaken a cycle
again when the additional native root disappears. Companion allocation lifetime must remain valid
throughout, even if a weak referent is cleared before native cleanup finishes.

## C extension copying

On Linux, Python native extensions expect to lookup Python C API functions in the global namespace and specify no explicit dependency on any libpython.
To isolate them, we copy them with a new name, change their `SONAME`, add a `DT_NEEDED` dependency on a copy of our libpython shared object, and finally load them with `RTLD_LOCAL`.
The ELF format is not really meant to allow such modifications after the fact.
The most widely used tool to do so, [patchelf](https://github.com/NixOS/patchelf), still sees regular bugfixes and can corrupt ELF files.

On Windows there is no global namespace so native extensions already have a dependency on our libpython DLL.
We copy them and just change the dependency to point to the context-local copy of libpython rather than the global one.

On macOS, while two-level namespaces exist, Python extensions historically use `-undefined dynamic_lookup` where they (just like in Linux) expect to find C API functions in any loaded image.
We have to apply a similar workaround as on Linux, copy to a new name, change the `LC_ID_DYLIB` to that name, and add a `LC_LOAD_DYLIB` section to make the linker load the symbols from our libpython.
This is currently not fully implemented.

Note that any code signatures are invalidated by this process.
