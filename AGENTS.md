# PROJECT KNOWLEDGE BASE

## OVERVIEW
GraalPy is an alternative implementation of Python. The reference implementation of Python is CPython and GraalPy aims to be as compatible with CPython as possible.
It consists of: Java (Truffle) + C (CPython C-API compatibility) + Python stdlib/overrides, built and tested via the `mx` build tool.

## STRUCTURE
```text
./
├── graalpython/                 # Core sources + stdlib + tests (multi-language)
│   ├── com.oracle.graal.python/ # Main Java implementation (Truffle AST, runtime, builtins)
│   ├── com.oracle.graal.python.cext/ # C-API (headers + C sources + adapted CPython modules)
│   ├── com.oracle.graal.python.test/ # Python-level + Java-level tests and runners
│   ├── lib-graalpython/         # GraalPy-specific Python modules/patches
│   └── lib-python/              # Vendored/adapted CPython stdlib + CPython tests
├── mx.graalpython/              # `mx` suite + helper commands (build/test/bench/bisect)
├── scripts/                     # Dev utilities (launcher, formatting hooks, codegen)
├── .github/workflows/           # GitHub Actions entrypoints
├── ci/                          # CI definitions (jsonnet/libsonnet)
├── docs/                        # User + contributor docs
├── benchmarks/                  # Benchmark harnesses
└── mxbuild/                     # GENERATED build artifacts (ignore for code navigation)
```

## WHERE TO LOOK
| Task | Location | Notes |
|------|----------|-------|
| Build / run | `docs/contributor/CONTRIBUTING.md`, `mx.graalpython/` | This repo is `mx`-first. The project build command is `mx python-jvm`; do not substitute generic `mx build` for normal build/test workflows. |
| Java runtime & Truffle nodes | `graalpython/com.oracle.graal.python/src/com/oracle/graal/python/{runtime,nodes,builtins}` | Main interpreter implementation. |
| C-API / native extensions | `graalpython/com.oracle.graal.python.cext/{include,src,modules}` | Mirrors CPython naming; many files are adapted from CPython. |
| Python stdlib overrides | `graalpython/lib-graalpython/` | GraalPy-specific modules executed at startup and/or used by builtins. |
| Vendored stdlib + CPython tests | `graalpython/lib-python/3/` | Large; treat as upstream-ish unless you are explicitly changing stdlib/tests. |
| Python-level tests | `graalpython/com.oracle.graal.python.test/src/tests/` | Includes tagged tests + C-API tests. Runner: `.../src/runner.py`. |
| CI pipelines | `.github/workflows/`, `ci.jsonnet`, `ci/` | Workflows typically drive `mx` gates/tags. |

## CONVENTIONS (DEVIATIONS)
- `mx` is the primary build/test entrypoint; suite definition lives in `mx.graalpython/suite.py`.
- By default always pass `--java-home=lookup:default` to `mx` to select the default JDK.
- `black` is configured but intentionally **disabled** for this repo (root `pyproject.toml`); line length is 120 and version locked to `23` for consistency.
- Formatting/linting is enforced via **pre-commit** with repo-specific hooks (Eclipse formatter, checkstyle, copyright), and pylint only on `mx.graalpython/*.py`.
- Large generated/build outputs exist in-tree (`mxbuild/`, `*.dist/`); do not use them as the source of truth when navigating code.
- Modifications to vendored CPython sources (`lib-python`...) should be marked with a comment like `# GraalPy change: very short explanation of why we deviate from CPython`. This does not apply to `graalpython/com.oracle.graal.python.test/src/tests` even if the files originally came from CPython. C files and headers follow more specific rules described in their respective AGENTS files.
- `@Cached`/`@Bind` arguments to specializations should go on separate lines.

## TRUFFLE DSL AND JIT RULES
When editing Java code, you should always be conscious of whether the code is on a path that is runtime-compiled by the JIT (most node specializations) or not (e.g., behind a `@TruffleBoundary`, after a `transferToInterpreter`, or in `initialize`/`postInitialize`). Refer to ../graal/truffle/docs/PartialEvaluation.md if present.

### RULES FOR RUNTIME-COMPILED CODE
- You **must not** use uncached nodes in runtime-compiled code. Some of those might be hidden behind methods on objects, such as `PDict#setItem` or `PythonObject#setAttribute`. Those methods need to be avoided too. Use cached nodes instead.
- You should profile code paths that are not always reached and introduce a non-trivial amount of code. Counted loops should be profiled too if they are not exploded.
- Most methods coming from the JDK and third-party libraries are not suitable for partial evaluation. In runtime-compiled code they need to be wrapped in a method with `@TruffleBoundary`. Exceptions are trivial methods like getters or `Math` methods that are intrinsics. String concatenation needs to be done behind a boundary too. Array copying should be done using `PythonUtils.arraycopy`. Enhanced `switch` statements must have a `default` branch even if it seems unreachable. Aborting on invariant violation should be done with `throw CompilerDirectives.shouldNotReachHere()`.
- Java `Math` intrinsics that can throw `ArithmeticException` will deopt every time they do and may cause deopt loops. Using them is allowed only in specializations with `rewriteOn = ArithmeticException`, otherwise you should use math from `PythonUtils` or `ExactMath`.
- Newly created helper nodes should have `@GenerateInline` and `@GenerateCached(false)` unless there is a specific reason to make them non-inlined. Bytecode operation nodes and `@Builtin` nodes should not be inlined.
- Many CPython API functions have node equivalents in `com.oracle.graal.python.lib`. You're encouraged to add more when appropriate.
- `PythonContext.get()`, `PythonLanguage.get()` and `PythonContext#getLanguage()` must pass an adopted node.
- Slow-path code may be placed behind `@TruffleBoundary`, but be very conservative in what you consider slow-path. If in doubt, prefer runtime-compiled.
- `@TruffleBoundary` methods are not allowed to take `VirtualFrame`. If the method calls nodes that take `VirtualFrame`, you should set up `BoundaryCallContext` around the boundary call and pass `null` frame into the nodes. You should not materialize the frame.
- When using `@Cached` on a context-specific language object (e.g. not a node, not a primitive, not PythonBuiltinClassType), you should use `weak = true` and the specialization must not be reachable when not in single-context mode. There must be an alternative/generic specialization that handles multi-context mode.

### RULES FOR CODE THAT ISN'T RUNTIME-COMPILED
- When writing code that is not runtime-compiled, you should prefer using uncached nodes and avoid profiles.
- `PythonContext.get(null)` and `PythonLanguage.get(null)` can look up the current context or language when a Python context is entered on the current thread. If you already have the context, use `context.getLanguage()` to get its language.
- When raising Python exceptions from code that is not runtime-compiled, use the `PRaiseNode.raiseStatic` family of methods. Do not pass a `null` location unless you know for sure that the exception location was set using `EncapsulatingNodeReference` (this is always true for C upcalls) or you're in initialization code that really has no location.

## ANTI-PATTERNS (THIS PROJECT)
- **Do not** base edits or reviews on `mxbuild/**` or `*.dist/**` outputs; change sources under `graalpython/**`, `mx.graalpython/**`, etc.
- To build the project locally, use `mx python-jvm`. Do **not** treat generic `mx build` as the repo's normal build command unless a task explicitly requires something narrower.
- Security reports: follow `SECURITY.md` (do **NOT** file public issues for vulnerabilities).
- C-API: heed CPython-style invariants in headers (e.g. `ceval.h`: **NEVER** nest `Py_BEGIN_ALLOW_THREADS` blocks; avoid mixing PyMem/PyObject allocators with `malloc`).
- Interop: foreign `executable` / `instantiable` objects are **never** called with keyword arguments (see `docs/user/Interoperability.md`).

## UNIQUE STYLES / GOTCHAS
- Builtins: implemented in Java classes annotated with `@CoreFunctions`; individual operations are Nodes annotated with `@Builtin` (see contributing guide).
- Parser work may require regenerating golden files (see `docs/contributor/CONTRIBUTING.md`).

## COMMANDS

* Import dependent suites / download deps
  `mx sforceimport`
* Build the project
  `mx python-jvm`
* Run after building
  `mx python -c 'print(42)'`
* Common local testing
    * Run cpyext tests
      `mx graalpytest cpyext`
    * Rerun a specific failing test
      `mx graalpytest TEST-SELECTOR`
    * Run JUnit tests
      `mx python-gate --tags python-junit`
* Building standalones for benchmarking
  - use `mx --env native-ee sforceimports && mx --env native-ee checkout-downstream compiler graal-enterprise` to get the right revisions
  - use `mx --env jvm-ee-libgraal` and `mx --env native-ee` to build the JAVA and NATIVE standalone distributions

## NOTES
- When searching for implementation, prefer `graalpython/com.oracle.graal.python/src/...` over vendored `lib-python` unless you are intentionally modifying upstream stdlib/tests.
- If you see very large files under `com.oracle.graal.python.cext/modules/_sqlite/` or `expat/`, treat them as upstream imports/adaptations (patch carefully).

## CODE REVIEW
- Verify that `CompilerAsserts` checks cannot fail, including checks for partial evaluation constants.
- Ensure GraalPy’s asymptotic time complexity is no worse than CPython’s for equivalent Python and C API operations, including amortized costs across repeated calls.

## PULL REQUESTS AND JIRA TICKETS

We use Jira and Bitbucket, and each PR name should reference a Jira ticket with the form [GR-XXXX] where XXXX is the ticket number. Don't use the ticket number in commit messages unless requested.
When asked to open pull requests, agents should ask for the Jira ticket number.
When asked to create a ticket, the `gdev-cli jira` tool can be used to create a ticket for the "Python" component.
When asked to create, run gates on, or check on the builds previously run on a pull request, use the `gdev-cli bitbucket` tool.
When asked to add default reviewers to a graalpython PR, that currently means michael.simacek@oracle.com, florian.angerer@oracle.com and stepan.sindelar@oracle.com.
