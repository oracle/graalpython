# com.oracle.graal.python.cext/ — CPYTHON C-API COMPAT

## OVERVIEW
C headers and native code implementing CPython C-API compatibility plus adapted builtin extension modules.

## WHERE TO LOOK
| Task | Location | Notes |
|------|----------|-------|
| Public C-API headers | `include/` | Mirrors CPython header structure. |
| Core C-API impl | `src/` | CPython-like file naming (`unicodeobject.c`, `typeobject.c`, ...). |
| Adapted extension modules | `modules/` | Large upstream-derived modules (e.g., `_sqlite`). |
| Embedded/third-party imports | `expat/`, `modules/_sqlite/sqlite/` | Treat as upstream; patch minimally. |

## CONVENTIONS / GOTCHAS
- Follow CPython invariants in headers (examples: do not nest `Py_BEGIN_ALLOW_THREADS`; “never mix allocators” warnings).
- Large unicode databases/headers are often generated (e.g., `unicodename_db.h`, `unicodedata_db.h`): avoid hand edits.

## CPYTHON SOURCE CONVENTION

In files derived from CPython under `src/`, `include/`, and `modules/`, preserve
CPython source verbatim, including comments, whitespace, declarations, and
generated Clinic wrappers, wherever GraalPy can use it as-is. Keep upstream
elements in their original order where possible.

- Wrap each unused top-level CPython element in its entirety with
  `#if 0 // GraalPy change` and `#endif // GraalPy change`. Keep the enclosed
  source verbatim and in place. Both guard comments are required. These
  GraalPy-only marker lines give the diff algorithm clear boundaries.
- For a definition GraalPy still uses, keep the CPython declaration verbatim
  and replace the affected statements or the entire body in place. Make these
  edits directly, without preprocessor guards. Put a `// GraalPy change` comment
  immediately above each replacement and briefly explain why it is needed.
  The shared declaration usually gives the diff algorithm enough context to
  align the definition with upstream. A merge conflict can help flag upstream
  changes to the same implementation for review.
- Make small declaration changes, such as adding an export annotation, directly
  in place and put a `// GraalPy change` comment immediately above the change.
- Put GraalPy-specific function implementations at the end of the file, after
  a `// GraalPy additions` comment.
- When restoring upstream code, copy the complete snippet exactly, including
  comments and blank lines. Remove obsolete markers only where the restored
  code matches upstream verbatim. Keep markers for remaining adaptations.

## ANTI-PATTERNS
- **NEVER** nest `Py_BEGIN_ALLOW_THREADS` blocks (see `include/ceval.h`).
- Never mix `PyMem_*` / `PyObject_*` allocators with platform `malloc` family.
