# pylint: disable=anomalous-backslash-in-string,line-too-long
suite = {
    # --------------------------------------------------------------------------------------------------------------
    #
    #  METADATA
    #
    # --------------------------------------------------------------------------------------------------------------
    "mxversion": "7.87.0",
    "name": "graalpython",
    "versionConflictResolution": "latest",

    "graalpython:pythonVersion": "3.13.18",
    "version_from": "sdk",
    "release_from": "sdk",
    "groupId": "org.graalvm.python",
    "url": "http://www.graalvm.org/python",

    "developer": {
        "name": "GraalVM Development",
        "email": "graalvm-dev@oss.oracle.com",
        "organization": "Oracle Corporation",
        "organizationUrl": "http://www.graalvm.org/",
    },

    "scm": {
        "url": "https://github.com/graalvm/graalpython",
        "read": "https://github.com/graalvm/graalpython.git",
        "write": "git@github.com:graalvm/graalpython.git",
    },

    # --------------------------------------------------------------------------------------------------------------
    #
    #  DEPENDENCIES
    #
    # --------------------------------------------------------------------------------------------------------------
    "imports": {
        "suites": [
            {
                "name": "truffle",
                "versionFrom": "regex",
                "subdir": True,
                "urls": [
                    {"url": "https://github.com/oracle/graal", "kind": "git"},
                ]
            },
            {
                "name": "sdk",
                "versionFrom": "truffle",
                "subdir": True,
                "urls": [
                    {"url": "https://github.com/oracle/graal", "kind": "git"},
                ]
            },
            {
                "name": "tools",
                "version": "18e65fb8eeb1348d180a9f7638c3c6e45c9557f4",
                "subdir": True,
                "urls": [
                    {"url": "https://github.com/oracle/graal", "kind": "git"},
                ],
            },
            {
                "name": "regex",
                "version": "18e65fb8eeb1348d180a9f7638c3c6e45c9557f4",
                "subdir": True,
                "urls": [
                    {"url": "https://github.com/oracle/graal", "kind": "git"},
                ]
            },
        ],
    },

    # --------------------------------------------------------------------------------------------------------------
    #
    #  REPOS
    #
    # --------------------------------------------------------------------------------------------------------------
    "repositories": {
        "python-public-snapshots": {
            "url": "https://curio.ssw.jku.at/nexus/content/repositories/snapshots",
            "licenses": ["GPLv2-CPE", "UPL", "BSD-new", "MIT", "PSF-License"]
        },
        "python-local-snapshots": {
            "url": "http://localhost",
            "licenses": ["GPLv2-CPE", "UPL", "BSD-new", "MIT", "PSF-License"]
        },
    },

    "defaultLicense": "UPL",

    "capture_suite_commit_info": True,

    # --------------------------------------------------------------------------------------------------------------
    #
    #  LIBRARIES
    #
    # --------------------------------------------------------------------------------------------------------------
    "libraries": {
        "SETUPTOOLS": {
            "urls": [
                "https://lafo.ssw.uni-linz.ac.at/pub/graal-external-deps/setuptools-40.6.3.zip",
            ],
            "digest": "sha512:16920fd41f398696c563417049472c0d81abb2d293ecb45bbbe97c12651669833e34eac238e2e4a6f8761ea58fb39806425d2741e88e8c3097fe2b5457ebf488",
        },
        "XZ-5.8.3": {
            "urls": [
                "https://lafo.ssw.uni-linz.ac.at/pub/graal-external-deps/xz-5.8.3.tar.gz",
            ],
            "packedResource": True,
            "digest": "sha512:bd77164795b5cbfbe864f64021e67e37f39cb9aba9abdd894d53fbb6857abe074923808918d1dc3bb0706253e726b2b9704cd0c3bc744d70e220c7356fa4995e",
        },
        "BOUNCYCASTLE-PROVIDER": {
            "digest": "sha512:33bbcbc3ad823898bda1fec8cea270fffa4688886b1c351afd93e713f41d29afd71aae9982cbe896d510aa98fece8b9a66c132536625801fe2c1af283a76e2b5",
            "sourceDigest": "sha512:5b2a7ba8fd37595716b6892def4278f420cd713c235d125afde081856abd50c4012a8fc8f039713a53f60d171dfa4d85f658ea9f4fbf7724e4e6913c46065c6b",
            "maven": {
              "groupId": "org.bouncycastle",
              "artifactId": "bcprov-jdk18on",
              "version": "1.85",
            },
            "moduleName": "org.bouncycastle.provider",
        },
        "BOUNCYCASTLE-PKIX": {
            "digest": "sha512:142ce817145f7348dc97f62872eac931280c578bc61ff4cfcff927d4247ab2bf15e858edf74f2549074c4685ebe8de1d815c42637eacdb65b344b741c2bf1415",
            "sourceDigest": "sha512:1b6b394cee211d396f3272de18cb4456de9407f39d983c990023255bac461302edf1e38b7acab47a3fd13dc082bc12468963a32d9371ffa3bef8db5e7da443c4",
            "maven": {
                "groupId": "org.bouncycastle",
                "artifactId": "bcpkix-jdk18on",
                "version": "1.85",
            },
            "moduleName": "org.bouncycastle.pkix",
        },
        "BOUNCYCASTLE-UTIL": {
            "digest": "sha512:1cf5011448dfaed7daea587807b9513961bdfd7b41ee5ce42444254dfa3677fdba78fe5191bca4ecf2a51eb3883be59f0374affc1efae3fd1728a64fa094027d",
            "sourceDigest": "sha512:e64e623f14caf4c4480164b63ae292bf20cde0f282494377325427d1324ed23478cd968aec6dcdd1c7d8da83af19d4b13588b9b6005eedde78cadca7bb5cf14e",
            "maven": {
                "groupId": "org.bouncycastle",
                "artifactId": "bcutil-jdk18on",
                "version": "1.85",
            },
            "moduleName": "org.bouncycastle.util",
        },
        "BZIP2": {
            "urls": [
                "https://lafo.ssw.uni-linz.ac.at/pub/graal-external-deps/graalpython/bzip2-1.0.8.tar.gz",
            ],
            "packedResource": True,
            "digest": "sha512:083f5e675d73f3233c7930ebe20425a533feedeaaa9d8cc86831312a6581cefbe6ed0d08d2fa89be81082f2a5abdabca8b3c080bf97218a1bd59dc118a30b9f3",
        },
        "NETBEANS-LIB-PROFILER": {
            "moduleName": "org.netbeans.modules.org-netbeans-lib-profiler",
            "digest": "sha512:1de81a0340c0266b41ba774600346ac977910663016a0afa22859cf1eb9d9e507de4f66e3f51d5bd9575b1d1f083765ecb9b30c4d43adb201f68b83257e8a17d",
            "sourceDigest": "sha512:92c50b8832e3a9afc93f9eaacdfc79cdf2487a74a9f5cf93c54bed50e904ef70ac6504018558d7183f074132c37fe57b21bc1e662a71c74c4201b75cdc5f8947",
            "maven": {
              "groupId": "org.netbeans.modules",
              "artifactId": "org-netbeans-lib-profiler",
              "version": "RELEASE120-1",
            },
        },
        "GRAALPYTHON_PYFLATE_BENCHMARK_RESOURCE" : {
            # just any reasonably sized .tar.gz or .tar.bz2 for running the benchmark
            "urls" : ["https://lafo.ssw.uni-linz.ac.at/pub/graal-external-deps/visualvm/visualvm-944-linux-amd64.tar.gz"],
            "digest" : "sha512:72982ca01cce9dfa876687ec7b9627b81e241e6cddc8dedb976a5d06d058a067f83f5c063dc07d7ed19730ffb54af8343eae8ca0cc156353f7b18530eef73c50"
        },
    },

    # --------------------------------------------------------------------------------------------------------------
    #
    #  PROJECTS
    #
    # --------------------------------------------------------------------------------------------------------------
    "externalProjects": {
        "lib.python": {
            "type": "python",
            "path": 'graalpython/lib-python',
            "source": [
                "3"
            ],
        },

        "lib.graalpython": {
            "type": "python",
            "path": 'graalpython/lib-graalpython',
            "source": [],
        },

        "util.scripts": {
            "type": "python",
            "path": 'scripts',
            "source": [],
        },

        "docs.user": {
            "type": "python",
            "path": 'docs/user',
            "source": [],
        },

        "docs.contributor": {
            "type": "python",
            "path": 'docs/contributor',
            "source": [],
        },

        "com.oracle.graal.python.cext": {
            "type": "python",
            "path": "graalpython/com.oracle.graal.python.cext",
            "source": [
                "include",
                "src",
                "modules"
            ],
        },

        "python-liblzma": {
            "type": "python",
            "path": "graalpython/python-liblzma",
            "source": [
                "src",
            ],
        },

        "com.oracle.graal.python.frozen": {
            "type": "python",
            "path": "graalpython/com.oracle.graal.python.frozen",
        },

        "com.oracle.graal.python.pegparser.generator": {
            "type": "python",
            "path": "graalpython/com.oracle.graal.python.pegparser.generator",
            "source": [],
        },

        "graalpy-virtualenv-seeder": {
            "type": "python",
            "path": "graalpy_virtualenv_seeder",
            "source": [],
        }
    },

    "projects": {
        "com.oracle.graal.python.pegparser": {
            "subDir": "graalpython",
            "sourceDirs": ["src"],
            "javaCompliance": "21+",
            "dependencies": [
                "regex:TREGEX",
                "truffle:TRUFFLE_ICU4J",
            ],
            "buildDependencies": [
                "com.oracle.graal.python.pegparser.generator",
            ],
            "checkstyle": "com.oracle.graal.python",
        },

        "com.oracle.graal.python.pegparser.test": {
            "subDir": "graalpython",
            "sourceDirs": ["src"],
            "testProject": True,
            "javaCompliance": "21+",
            "dependencies": [
                "com.oracle.graal.python.pegparser",
                "mx:JUNIT",
            ],
        },

        "com.oracle.graal.python.pegparser.generator": {
            "subDir": "graalpython",
            "class": "CMakeNinjaProject",
            "ninja_targets": [
                "all",
            ],
            "results": [
                "Parser.java",
                "Python.asdl.stamp",
            ]
        },

        "com.oracle.graal.python.shell": {
            "subDir": "graalpython",
            "sourceDirs": ["src"],
            "dependencies": [
                "sdk:POLYGLOT",
                "sdk:LAUNCHER_COMMON",
                "sdk:JLINE3",
                "sdk:MAVEN_DOWNLOADER",
            ],
            "requires": [
                "java.management",
                "java.xml",
            ],
            "jacoco": "include",
            "javaCompliance": "21+",
            "checkstyle": "com.oracle.graal.python",
        },

        "com.oracle.graal.python.annotations": {
            "subDir": "graalpython",
            "sourceDirs": ["src"],
            "jacoco": "include",
            "javaCompliance": "21+",
            "checkstyle": "com.oracle.graal.python",
        },

        # GRAALPYTHON-PROCESSOR
        "com.oracle.graal.python.processor": {
            "subDir": "graalpython",
            "sourceDirs": ["src"],
            "dependencies": [
                "com.oracle.graal.python.annotations"
            ],
            "requires": [
                "java.compiler",
                "jdk.compiler",
            ],
            "jacoco": "exclude",
            "javaCompliance": "21+",
            "checkstyle": "com.oracle.graal.python",
        },

        # FROZEN MODULES
        "com.oracle.graal.python.frozen": {
            "subDir": "graalpython",
            "vpath": True,
            "type": "GraalpythonFrozenProject",
            "args": [
                "<path:com.oracle.graal.python.frozen>/freeze_modules.py",
                "--python-lib",
                "<suite:graalpython>/graalpython/lib-python/3",
                "--binary-dir",
                "<output_root:com.oracle.graal.python.frozen>/com/oracle/graal/python/builtins/objects/module/",
                "--sources-dir",
                "<path:com.oracle.graal.python>/src/com/oracle/graal/python/builtins/objects/module/",
            ],
            "platformDependent": False,
            "buildDependencies": [
                "com.oracle.graal.python",
                "GRAALPYTHON-LAUNCHER",
                "regex:TREGEX",
            ],
        },

        "com.oracle.graal.python.resources": {
            "subDir": "graalpython",
            "sourceDirs": ["src"],
            "dependencies": [
                "GRAALPYTHON",
                "truffle:TRUFFLE_API",
            ],
            "jacoco": "include",
            "javaCompliance": "21+",
            "checkstyle": "com.oracle.graal.python",
            "annotationProcessors": [
                "truffle:TRUFFLE_DSL_PROCESSOR"
            ],
            "workingSets": "Truffle,Python",
            "spotbugsIgnoresGenerated": True,
        },

        # GRAALPYTHON
        "com.oracle.graal.python": {
            "subDir": "graalpython",
            "sourceDirs": ["src"],
            "jniHeaders": True,
            "dependencies": [
                "com.oracle.graal.python.annotations",
                "com.oracle.graal.python.pegparser",
                "truffle:TRUFFLE_API",
                "tools:TRUFFLE_PROFILER",
                "sdk:POLYGLOT",
                "sdk:WORD",
                "truffle:TRUFFLE_XZ",
                "truffle:TRUFFLE_ICU4J",
                "regex:TREGEX",
            ],
            "requires": [
                "java.logging",
                "java.management",
                "java.xml",
                "jdk.management",
                "jdk.unsupported",
                "jdk.security.auth",
            ],
            "jacoco": "include",
            "javaCompliance": "21+",
            "checkstyleVersion": "10.7.0",
            "annotationProcessors": [
                "GRAALPYTHON_PROCESSOR",
                "truffle:TRUFFLE_DSL_PROCESSOR"
            ],
            "forceJavac": True, # GRAALPYTHON_PROCESSOR is not compatible with ECJ
            "workingSets": "Truffle,Python",
            "spotbugsIgnoresGenerated": True,
        },

        "com.oracle.graal.python.bouncycastle": {
            "subDir": "graalpython",
            "sourceDirs": ["src"],
            "dependencies": [
                "GRAALPYTHON",
                "BOUNCYCASTLE-PROVIDER",
                "BOUNCYCASTLE-PKIX",
                "BOUNCYCASTLE-UTIL",
            ],
            "requires": [
                "java.logging",
                "java.management",
                "jdk.management",
                "jdk.unsupported",
                "jdk.security.auth",
            ],
            "jacoco": "include",
            "checkstyle": "com.oracle.graal.python",
            "javaCompliance": "21+",
            "workingSets": "Truffle,Python",
            "spotbugsIgnoresGenerated": True,
        },

        # GRAALPYTHON_UNIT_TESTS
        "com.oracle.graal.python.test": {
            "subDir": "graalpython",
            "sourceDirs": ["src"],
            "dependencies": [
                "com.oracle.graal.python.shell",
                "com.oracle.graal.python",
                "com.oracle.graal.python.test.integration",
                "truffle:TRUFFLE_TCK",
                "mx:JUNIT",
                "NETBEANS-LIB-PROFILER",
            ],
            "requires": [
                "java.management",
                "jdk.management",
                "jdk.unsupported",
                "java.logging",
            ],
            "jacoco": "exclude",
            "checkstyle": "com.oracle.graal.python",
            "javaCompliance": "21+",
            "annotationProcessors": [
                "GRAALPYTHON_PROCESSOR",
                "truffle:TRUFFLE_DSL_PROCESSOR"
            ],
            "workingSets": "Truffle,Python",
            "testProject": True,
            "javaProperties": {
                # This is used to discover some files needed for the tests that
                # normally live in GraalPython source tree
                "test.graalpython.home": "<suite:graalpython>/graalpython"
            },
        },

        # GRAALPYTHON_INTEGRATION_UNIT_TESTS
        "com.oracle.graal.python.test.integration": {
            "subDir": "graalpython",
            "sourceDirs": ["src"],
            "dependencies": [
                "mx:JUNIT",
                "sdk:GRAAL_SDK",
            ],
            "requires": [
                "java.management",
                "jdk.management",
                "jdk.unsupported",
                "java.logging",
            ],
            "jacoco": "exclude",
            "checkstyle": "com.oracle.graal.python",
            "javaCompliance": "21+",
            "workingSets": "Truffle,Python",
            "testProject": True,
        },

        # GRAALPYTHON BENCH
        "com.oracle.graal.python.benchmarks": {
            "subDir": "graalpython",
            "sourceDirs": ["java"],
            "dependencies": [
                "com.oracle.graal.python",
                "sdk:POLYGLOT",
                "sdk:LAUNCHER_COMMON",
                "mx:JMH_1_21"
            ],
            "requires": [
                "java.logging",
            ],
            "jacoco": "exclude",
            "checkstyle": "com.oracle.graal.python",
            "javaCompliance": "21+",
            "annotationProcessors": ["mx:JMH_1_21"],
            "workingSets": "Truffle,Python",
            "spotbugsIgnoresGenerated": True,
            "testProject": True,
        },

        "com.oracle.graal.python.tck": {
            "subDir": "graalpython",
            "sourceDirs": ["src"],
            "dependencies": [
                "sdk:POLYGLOT_TCK",
                "mx:JUNIT"
            ],
            "checkstyle": "com.oracle.graal.python",
            "javaCompliance": "21+",
            "workingSets": "Truffle,Python",
            "jacoco": "exclude",
        },

        "python-venvlauncher": {
            "subDir": "graalpython",
            "native":  "executable",
            "deliverable": "venvlauncher",
            "os_arch": {
                "windows": {
                    "<others>": {
                        "defaultBuild": True,
                    },
                },
                "<others>": {
                    "<others>": {
                        "defaultBuild": False,
                    },
                },
            },
        },

        "python-macos-launcher": {
            "subDir": "graalpython",
            "native":  "executable",
            "deliverable": "macos-venvlauncher",
            "os_arch": {
                "darwin": {
                    "<others>": {
                        "defaultBuild": True,
                    },
                },
                "<others>": {
                    "<others>": {
                        "defaultBuild": False,
                    },
                },
            },
        },

        "python-libbz2": {
            "subDir": "graalpython",
            "class": "CMakeNinjaProject",
            "max_jobs": "4",
            "vpath": True,
            "ninja_targets": ["<lib:bz2support>"],
            "ninja_install_targets": ["install"],
            "results": [
                "bin/<lib:bz2support>",
            ],
            "cmakeConfig": {
                "CMAKE_BUILD_TYPE": "<graalpy_cmake_build_type>",
                "BZIP2_ROOT": "<path:BZIP2>",
                "BZIP2_VERSION_MAJOR": "1",
                "BZIP2_VERSION_MINOR": "0",
                "BZIP2_VERSION_PATCH": "8",
            },
            "os_arch": {
                "windows": {
                    "<others>": {
                        "defaultBuild": False,
                        "multitarget": {
                            "libc": ["default"],
                        },
                    },
                },
                "<others>": {
                    "<others>": {
                        "defaultBuild": True,
                        "multitarget": [
                            {"libc": ["glibc", "default"]},
                            {"libc": ["musl"], "variant": ["swcfi"]},
                        ],
                    },
                },
            },
            "buildDependencies": [
                "BZIP2",
            ],
            "buildEnv": {
                "ARCH": "<arch>",
                "OS": "<os>",
            },
        },

        "python-liblzma": {
            "subDir": "graalpython",
            "class": "CMakeNinjaProject",
            "max_jobs": "8",
            "vpath": True,
            "ninja_targets": ["<lib:lzmasupport>"],
            "ninja_install_targets": ["install"],
            "results": [
                "bin/<lib:lzmasupport>",
            ],
            "cmakeConfig": {
                "XZ_SRC": "<path:XZ-5.8.3>",
                "XZ_VERSION_MAJOR": "5",
                "XZ_VERSION_MINOR": "8",
                "XZ_VERSION_PATCH": "3",
            },
            "os_arch": {
                "windows": {
                    "<others>": {
                        "defaultBuild": False,
                        "multitarget": {
                            "libc": ["default"],
                        },
                    },
                },
                "<others>": {
                    "<others>": {
                        "defaultBuild": True,
                        "multitarget": [
                            {"libc": ["glibc", "default"]},
                            {"libc": ["musl"], "variant": ["swcfi"]},
                        ],
                    },
                },
            },
            "buildDependencies": [
                "XZ-5.8.3",
            ],
        },

        "graalpy-versions": {
            "subDir": "graalpython",
            "class": "CMakeNinjaProject",
            "multitarget": [
                {"libc": ["glibc", "default"]},
                {"libc": ["musl"], "variant": ["swcfi"]},
            ],
            "max_jobs": "1",
            "ninja_targets": ["all"],
            "cmakeConfig": {
                "GRAALPY_VER": "<py_ver:binary><graal_ver:binary><release_level:binary><abi_version>",
                "GRAALPY_ABIFLAGS": "<graalpy_abiflags>",
                "GRAALPY_SOABI": "<graalpy_soabi>",
                "GRAALPY_EXT_SUFFIX": "<graalpy_ext>",
                "GRAALPY_MULTIARCH": "<graalpy_multiarch>",
            },
            "results": [
                "graalpy_versions"
            ],
        },

        "graalpy-pyconfig": {
            "subDir": "graalpython",
            "class": "CMakeNinjaProject",
            "multitarget": [
                {"libc": ["glibc", "default"]},
                {"libc": ["musl"], "variant": ["swcfi"]},
            ],
            "max_jobs": "1",
            "ninja_targets": ["all"],
            "cmakeConfig": {
                "GRAALPY_VERSION": "<graal_ver:default>",
                "GRAALPY_VERSION_NUM": "<graal_ver:hex>",
                "GRAALPY_SYSCONFIGDATA_NAME": "<graalpy_sysconfigdata>",
                "GRAALPY_SYSCONFIG_ABIFLAGS": "<graalpy_abiflags>",
                "GRAALPY_SYSCONFIG_EXT_SUFFIX": "<graalpy_ext>",
                "GRAALPY_SYSCONFIG_GIL_DISABLED": "0",
                "GRAALPY_SYSCONFIG_MULTIARCH": "<graalpy_multiarch>",
                "GRAALPY_SYSCONFIG_SOABI": "<graalpy_soabi>",
                "GRAALPY_SYSCONFIG_VERSION": "<py_ver:major_minor>",
            },
            "results": [
                "pyconfig.h",
            ],
            "os_arch": {
                "windows": {
                    "<others>": {},
                },
                "<others>": {
                    "<others>": {
                        "results": [
                            "<graalpy_sysconfigdata>.py",
                        ],
                    },
                },
            },
        },

        "com.oracle.graal.python.cext": {
            "subDir": "graalpython",
            "class": "CMakeNinjaProject",
            "max_jobs": "8",
            "vpath": True,
            "use_jdk_headers": True, # not actually, just making mx happy
            "ninja_targets": ["all"],
            "ninja_install_targets": ["install"],
            "os_arch": {
                "windows": {
                    "<others>": {
                        "multitarget": {
                            "libc": ["default"],
                        },
                        "cmakeConfig": {
                            # Possible/useful build types:
                            # "Release": highest opt level, no debugging symbols, no assertions, -DNDEBUG, etc.
                            # "RelWithDebInfo": medium opt level, with debugging symbols, no assertions, -DNDEBUG
                            # "Debug": no opt level, debugging symbols, assertions, ...
                            "CMAKE_BUILD_TYPE": "<graalpy_cmake_build_type>",
                            "CAPI_INC_DIR": "<output_root:com.oracle.graal.python>/jni_gen",
                            "PYCONFIG_INCLUDE_DIR": "<output_root:graalpy-pyconfig>/<os>-<arch>/<multitarget_libc_selection>",
                            "GRAALPY_PARENT_DIR": "<suite_parent:graalpython>",
                            "GRAALPY_EXT": "<graalpy_ext>",
                            "LIBFFI_DIST": "<output_root:truffle:LIBFFI_DIST>/<os>-<arch>/<multitarget_libc_selection>/"
                        },
                        "results": [
                            "bin/<lib:python-native>",
                            "bin/python-native.lib",
                            "bin/modules/_sqlite3<graalpy_ext>",
                            "bin/modules/_cpython_sre<graalpy_ext>",
                            "bin/modules/_cpython_unicodedata<graalpy_ext>",
                            "bin/modules/_sha3<graalpy_ext>",
                            "bin/modules/_testcapi<graalpy_ext>",
                            "bin/modules/_testlimitedcapi<graalpy_ext>",
                            "bin/modules/_testbuffer<graalpy_ext>",
                            "bin/modules/_testmultiphase<graalpy_ext>",
                            "bin/modules/_testsinglephase<graalpy_ext>",
                            "bin/modules/_ctypes<graalpy_ext>",
                            "bin/modules/_ctypes_test<graalpy_ext>",
                            "bin/modules/pyexpat<graalpy_ext>",
                        ],
                    },
                },
                "<others>": {
                    "<others>": {
                        "multitarget": [
                            {"libc": ["glibc", "default"]},
                            {"libc": ["musl"], "variant": ["swcfi"]},
                        ],
                        "cmakeConfig": {
                            # Possible/useful build types:
                            # "Release": highest opt level (e.g. -O3, -lto), no debugging symbols, no assertions, -DNDEBUG, etc.
                            # "RelWithDebInfo": medium opt level (e.g. -O2, -lto), with debugging symbols, no assertions, -DNDEBUG
                            # "Debug": no opt level, debugging symbols, assertions, ...
                            "CMAKE_BUILD_TYPE": "<graalpy_cmake_build_type>",
                            "CAPI_INC_DIR": "<output_root:com.oracle.graal.python>/jni_gen",
                            "PYCONFIG_INCLUDE_DIR": "<output_root:graalpy-pyconfig>/<os>-<arch>/<multitarget_libc_selection>/",
                            "GRAALPY_PARENT_DIR": "<suite_parent:graalpython>",
                            "GRAALPY_EXT": "<graalpy_ext>",
                            "LIBFFI_DIST": "<output_root:truffle:LIBFFI_DIST>/<os>-<arch>/<multitarget_libc_selection>/"
                        },
                        "results": [
                            "bin/<lib:python-native>",
                            "bin/modules/_sqlite3<graalpy_ext>",
                            "bin/modules/_cpython_sre<graalpy_ext>",
                            "bin/modules/_cpython_unicodedata<graalpy_ext>",
                            "bin/modules/_sha3<graalpy_ext>",
                            "bin/modules/_testcapi<graalpy_ext>",
                            "bin/modules/_testlimitedcapi<graalpy_ext>",
                            "bin/modules/_testbuffer<graalpy_ext>",
                            "bin/modules/_testmultiphase<graalpy_ext>",
                            "bin/modules/_testsinglephase<graalpy_ext>",
                            "bin/modules/_ctypes<graalpy_ext>",
                            "bin/modules/_ctypes_test<graalpy_ext>",
                            "bin/modules/pyexpat<graalpy_ext>",
                            "bin/modules/termios<graalpy_ext>",
                        ],
                    },
                },
            },
            "buildDependencies": [
                "graalpy-pyconfig",
                "com.oracle.graal.python",
                "truffle:LIBFFI_DIST",
            ],
        },

        "python-libzsupport": {
            "subDir": "graalpython",
            "native": "shared_lib",
            "deliverable": "zsupport",
            "buildDependencies": [],
            "cflags": [
                "-DNDEBUG", "-O3", "-Werror",
            ],
            "ldlibs": ["-lz"],
            "os_arch": {
                "windows": {
                    "<others>": {
                        "defaultBuild": False,
                        "multitarget": {
                            "libc": ["default"],
                        },
                    },
                },
                "<others>": {
                    "<others>": {
                        "defaultBuild": True,
                        "multitarget": [
                            {"libc": ["glibc", "default"]},
                            {"libc": ["musl"], "variant": ["swcfi"]},
                        ],
                    },
                },
            },
        },

        "python-libposix": {
            "subDir": "graalpython",
            "native": "shared_lib",
            "deliverable": "posix",
            "buildDependencies": [],
            "cflags": [
                "-DNDEBUG", "-O3",
            ],
            "os_arch": {
                "windows": {
                    "<others>": {
                        "ldlibs": ["Ws2_32.lib", "Version.lib"],
                        "multitarget": {
                            "libc": ["default"],
                        },
                    },
                },
                "darwin": {
                    "<others>": {
                        "cflags": ["-Wall", "-Werror"],
                        "multitarget": {
                            "libc": ["default"],
                        },
                    },
                },
                "<others>": {
                    "<others>": {
                        "cflags": ["-Wall", "-Werror"],
                        "ldlibs": ["-lutil", "-lrt"],
                        "multitarget": [
                            {"libc": ["glibc", "default"]},
                            {"libc": ["musl"], "variant": ["swcfi"]},
                        ],
                    },
                },
            },
        },

        "python-lib": {
            "class": "PythonResourceProject",
            "sourceDir": "graalpython/lib-python/3",
            "type": "dir",
            "prefix": "",
            "ignorePatterns": [
                # The isolation runner imports this fixture in a fresh standalone process.
                "[/\\\\]test[/\\\\](?!support[/\\\\]|_isolated_sample\\.py\\Z)",
                "[/\\\\]tests[/\\\\]",
                "[/\\\\]idle_test[/\\\\]",
            ],
            "buildDependencies": [
                "GRAALPYTHON",
                "GRAALPYTHON-LAUNCHER",
            ],
            "license": ["PSF-License"],
        },

        "python-libgraalpy": {
            "class": "PythonResourceProject",
            "sourceDir": "graalpython/lib-graalpython",
            "prefix": "",
            "ignorePatterns": [],
            "buildDependencies": [
                "GRAALPYTHON",
                "GRAALPYTHON-LAUNCHER",
            ],
            "license": ["UPL", "MIT"],
        },

        "graalpy_licenses": {
            "class": "StandaloneLicenses",
            "community_license_file": "LICENSE.txt",
            "community_3rd_party_license_file": "THIRD_PARTY_LICENSE.txt",
        },

        "graalpy_graalos_standalone_payload": {
            "subDir": "graalpython",
            "class": "CMakeNinjaProject",
            "defaultBuild": False,
            "max_jobs": "1",
            "ninja_targets": ["all"],
            "results": [
                "bin/<exe:graalpy>",
                "bin/<exe:python>",
                "bin/<exe:python3>",
                "bin/<exe:graalpy-config>",
                "libexec/<exe:graalpy-polyglot-get>",
                "config.json",
                "lib/graalos/graalpy-sandbox-launcher",
                "lib/graalos/graalpy-sandbox-expand-config",
                "lib/graalos/graalpy-sandbox-fsmappings",
                "lib/graalos/graalhost",
                "lib/graalos/libc.so",
                "lib/graalos/libbinsweep.so",
                "lib/graalos/sysroot/lib/libc++.so",
                "lib/graalos/sysroot/lib/libc++.so.1",
                "lib/graalos/sysroot/lib/libc++.so.1.0",
                "lib/graalos/sysroot/lib/libc++abi.so",
                "lib/graalos/sysroot/lib/libc++abi.so.1",
                "lib/graalos/sysroot/lib/libc++abi.so.1.0",
                "lib/graalos/sysroot/lib/libunwind.so",
                "lib/graalos/sysroot/lib/libunwind.so.1",
                "lib/graalos/sysroot/lib/libunwind.so.1.0",
            ],
            "cmakeConfig": {
                "GRAALPY_LAUNCHER": "<exe:graalpy>",
                "PYTHON_LAUNCHER": "<exe:python>",
                "PYTHON3_LAUNCHER": "<exe:python3>",
                "GRAALPY_CONFIG_LAUNCHER": "<exe:graalpy-config>",
                "GRAALPY_POLYGLOT_GET_LAUNCHER": "<exe:graalpy-polyglot-get>",
                "GRAALPY_SUITE_PARENT": "<suite_parent:graalpython>",
            },
        },

        "graalpy_thin_launcher": {
            "class": "ThinLauncherProject",
            "mainClass": "com.oracle.graal.python.shell.GraalPythonMain",
            "jar_distributions": ["graalpython:GRAALPYTHON-LAUNCHER"],
            "relative_home_paths": {
                "python": "..",
            },
            "relative_jre_path": "../jvm",
            "relative_module_path": "../modules",
            "relative_extracted_lib_paths": {
                "truffle.attach.library": "../jvmlibs/<lib:truffleattach>",
            },
            "liblang_relpath": "../lib/<lib:pythonvm>",
            "default_vm_args": [
                "--vm.Xss16777216", # request 16M of stack
                '--vm.-enable-native-access=org.graalvm.shadowed.jline',
                '<bcflags>',
            ],
            "multitarget": [
                {"os": ["linux"], "libc": ["glibc", "default"], "compiler": ["llvm-toolchain", "host", "*"]},
                {"os": ["linux"], "libc": ["musl"], "variant": ["swcfi"]},
                {"os": ["windows", "darwin"], "libc": ["default"]},
            ],
        },

        "libpythonvm": {
            "class": "LanguageLibraryProject",
            "dependencies": [
                "GRAALPY_STANDALONE_DEPENDENCIES",
            ],
            "buildDependencies": [
                "GRAALPY_STANDALONE_COMMON",
            ],
            "build_args": [
                # From mx.graalpython/native-image.properties
                "--add-exports", "org.graalvm.nativeimage/org.graalvm.nativeimage.impl=ALL-UNNAMED",
                "--add-exports", "org.graalvm.py/com.oracle.graal.python.builtins.objects.ssl=ALL-UNNAMED",
                "-R:StackSize=16777216",
                "-H:+AddAllCharsets",
                "-H:IncludeLocales=no,be,ro,ru,es,se,in,ka,hu,hr,bg,is,mk,da,nn,cs,sq,fr,pl,fo,bs,kl,fa,sv,it,uk,af,tg,ps,de",
                # Configure launcher
                "-Dorg.graalvm.launcher.class=com.oracle.graal.python.shell.GraalPythonMain",
                # GraalPy standalone specific flags
                # uncomment to disable JLine FFM provider at native image build time
                #'-Dorg.graalvm.shadowed.org.jline.terminal.ffm.disable=true',
                '--enable-native-access=org.graalvm.shadowed.jline',
                "-Dpolyglot.python.PosixModuleBackend=native",
                "-Dpolyglot.python.Sha3ModuleBackend=native",
                "-Dpolyglot.python.CompressionModulesBackend=native",
                "-Dpolyglot.python.PyExpatModuleBackend=native",
                "-Dpolyglot.python.UnicodeCharacterDatabaseNativeFallback=true",
            ],
            "dynamicBuildArgs": "libpythonvm_build_args",
        },
    },

    "licenses": {
        "PSF-License": {
            "name": "Python Software Foundation License",
            "url": "https://docs.python.org/3/license.html",
        },
        "UPL": {
            "name": "Universal Permissive License, Version 1.0",
            "url": "http://opensource.org/licenses/UPL",
        },
    },

    # --------------------------------------------------------------------------------------------------------------
    #
    #  DISTRIBUTIONS
    #
    # --------------------------------------------------------------------------------------------------------------
    "distributions": {
        # We need the versions twice (even though that's silly), because
        # otherwise they will not get included in both the resources jar and
        # the language jar.
        "GRAALPYTHON_VERSIONS_RES": {
            "platformDependent": True,
            "hashEntry": "META-INF/resources/<graalpy_resource_platform>/versions.sha256",
            "fileListEntry": "META-INF/resources/<graalpy_resource_platform>/versions.files",
            "type": "dir",
            "layout": {
                "./META-INF/resources/<graalpy_resource_platform>/graalpy_versions": "dependency:graalpy-versions/<os>-<arch>/<multitarget_libc_selection>/graalpy_versions",
            },
            "platforms": [
                "linux-amd64",
                "linux-amd64-musl-swcfi",
                "linux-aarch64",
                "darwin-amd64",
                "darwin-aarch64",
                "windows-amd64",
            ],
        },
        "GRAALPYTHON_VERSIONS_MAIN": {
            "type": "dir",
            "layout": {
                "./": "dependency:graalpy-versions/<os>-<arch>/<multitarget_libc_selection>/graalpy_versions",
            },
        },

        "GRAALPYTHON-LAUNCHER": {
            "moduleInfo": {
                "name": "org.graalvm.py.launcher",
                "exports": [
                    "com.oracle.graal.python.shell to org.graalvm.launcher",
                    # Exported to be accessible from readline callbacks
                    "com.oracle.graal.python.shell",
                ],
            },
            "useModulePath": True,
            "dependencies": [
                "com.oracle.graal.python.shell",
            ],
            "distDependencies": [
                "sdk:POLYGLOT",
                "sdk:LAUNCHER_COMMON",
                "sdk:JLINE3",
                "sdk:MAVEN_DOWNLOADER",
                "sdk:NATIVEIMAGE",
            ],
            "description": "GraalPy, a high-performance embeddable Python 3 runtime. This artifact provides a command-line launcher for GraalPy.",
            "maven": {
                "groupId": "org.graalvm.python",
                "artifactId": "python-launcher",
                "tag": ["default", "public"],
            },
        },

        "GRAALPYTHON_NATIVE_LIBS": {
            "native": True,
            "platformDependent": True,
            "type": "dir",
            "os_arch": {
                "windows": {
                    "<others>": {
                        "layout": {
                            "<graalpy_resource_platform>/": [
                                "dependency:com.oracle.graal.python.cext/<os>-<arch>/<multitarget_libc_selection>/bin/*",
                                "dependency:python-libposix/<os>-<arch>/<multitarget_libc_selection>/*",
                                "dependency:python-libbz2/<os>-<arch>/<multitarget_libc_selection>/bin/*",
                            ]
                        },
                    },
                },
                "<others>": {
                    "<others>": {
                        "layout": {
                            "<graalpy_resource_platform>/": [
                                "dependency:com.oracle.graal.python.cext/<os>-<arch>/<multitarget_libc_selection>/bin/*",
                                "dependency:python-libzsupport/<os>-<arch>/<multitarget_libc_selection>/*",
                                "dependency:python-libposix/<os>-<arch>/<multitarget_libc_selection>/*",
                                "dependency:python-libbz2/<os>-<arch>/<multitarget_libc_selection>/bin/*",
                                "dependency:python-liblzma/<os>-<arch>/<multitarget_libc_selection>/bin/*",
                            ]
                        },
                    },
                },
            },
            "platforms": [
                "linux-amd64",
                "linux-aarch64",
                "darwin-amd64",
                "darwin-aarch64",
                "windows-amd64",
            ],
            "description": "Contains the JNI native lib, the C API and support libs.",
            "maven": False,
        },

        "GRAALPYTHON_RESOURCES": {
            "platformDependent": False,
            "moduleInfo": {
                "name": "org.graalvm.py.resources",
            },
            "useModulePath": True,
            "dependencies": [
                "com.oracle.graal.python.resources",
                "GRAALPYTHON_VERSIONS_RES",
                "GRAALPYTHON_NI_RESOURCES",
                "GRAALPYTHON_LIBPYTHON_RESOURCES",
                "GRAALPYTHON_LIBGRAALPY_RESOURCES",
                "GRAALPYTHON_INCLUDE_RESOURCES",
                "GRAALPYTHON_NATIVE_RESOURCES",
            ],
            "distDependencies": [
                "GRAALPYTHON",
                "truffle:TRUFFLE_API",
            ],
            "requires": [
                "java.base",
            ],
            "compress": True,
            "description": "GraalPy, a high-performance embeddable Python 3 runtime. This artifact includes the GraalPy standard library. It is not recommended to depend on the artifact directly. Instead, use \'org.graalvm.polyglot:python\' or \'org.graalvm.polyglot:python-community\' to ensure all dependencies are pulled in correctly.",
            "maven": {
                "artifactId": "python-resources",
                "groupId": "org.graalvm.python",
                "tag": ["default", "public"],
            },
            "license": [
                "UPL",
                "MIT",
                "PSF-License",
            ],
        },

        "GRAALPYTHON_BOUNCYCASTLE": {
            "dependencies": [
                "com.oracle.graal.python.bouncycastle",
            ],
            "distDependencies": [
                "GRAALPYTHON",
                "truffle:TRUFFLE_API",
                "tools:TRUFFLE_PROFILER",
                "regex:TREGEX",
                "sdk:POLYGLOT",
                "sdk:NATIVEIMAGE",
                "sdk:COLLECTIONS",
                "truffle:TRUFFLE_ICU4J",
                "truffle:TRUFFLE_XZ",
            ],
            "exclude": [
                "BOUNCYCASTLE-PROVIDER",
                "BOUNCYCASTLE-PKIX",
                "BOUNCYCASTLE-UTIL",
            ],
            "optionalDependencies": [
                "BOUNCYCASTLE-PROVIDER",
                "BOUNCYCASTLE-PKIX",
                "BOUNCYCASTLE-UTIL",
            ],
            "description": "Optional GraalPy BouncyCastle integration.",
            "maven": {
                "artifactId": "python-bouncycastle-support",
                "groupId": "org.graalvm.python",
                "tag": ["public"],
            },
        },

        "GRAALPYTHON": {
            "moduleInfo": {
                "name": "org.graalvm.py",
                "exports": [
                    "com.oracle.graal.python.* to org.graalvm.py.enterprise",
                    "com.oracle.graal.python.builtins.objects.ssl to graalpython.bouncycastle",
                    "com.oracle.graal.python.runtime.platform to org.graalvm.py.resources",
                    "com.oracle.graal.python.runtime.crypto",
                ],
                "uses": [
                    "com.oracle.graal.python.runtime.crypto.BouncyCastleSupport",
                    "com.oracle.graal.python.runtime.platform.GraalPyPlatformInfoProvider",
                ],
            },
            "useModulePath": True,
            "dependencies": [
                "GRAALPYTHON_VERSIONS_MAIN",
                "com.oracle.graal.python",
                "com.oracle.graal.python.frozen",
            ],
            "distDependencies": [
                "truffle:TRUFFLE_API",
                "tools:TRUFFLE_PROFILER",
                "regex:TREGEX",
                "sdk:POLYGLOT",
                "sdk:NATIVEIMAGE",
                "sdk:COLLECTIONS",
                "sdk:WORD",
                "truffle:TRUFFLE_ICU4J",
                "truffle:TRUFFLE_XZ",
            ],
            "requires": [
                "java.base",
                "java.logging",
                "java.management",
                "jdk.management",
                "jdk.unsupported",
                "jdk.security.auth",
            ],
            "description": "GraalPy, a high-performance embeddable Python 3 runtime. This artifact includes the core language runtime without standard libraries. It is not recommended to depend on the artifact directly. Instead, use \'org.graalvm.polyglot:python\' or \'org.graalvm.polyglot:python-community\' to ensure all dependencies are pulled in correctly.",
            "maven": {
                "artifactId": "python-language",
                "groupId": "org.graalvm.python",
                "tag": ["default", "public"],
            },
            "noMavenJavadoc": True,
            "license": [
                "UPL",
                "MIT",
                "PSF-License",
            ],
        },

        "PYTHON_POM": {
            "type": "pom",
            "runtimeDependencies": [
                "GRAALPYTHON",
                "GRAALPYTHON_RESOURCES",
                "truffle:TRUFFLE_RUNTIME",
            ],
            "description": "GraalPy, a high-performance embeddable Python 3 runtime. This POM dependency includes GraalPy dependencies and Truffle Community Edition.",
            "maven": {
                "groupId": "org.graalvm.python",
                "artifactId": "python",
                "tag": ["default", "public"],
            },
            "license": [
                "UPL",
                "MIT",
                "PSF-License",
            ],
        },

        "GRAALPYTHON_PROCESSOR": {
            "dependencies": [
                "com.oracle.graal.python.processor",
            ],
            "description": "GraalPy Java annotations processor",
            "overlaps": ["GRAALPYTHON"], # sharing the annotations
            "maven": False,
        },

        "GRAALPYTHON_UNIT_TESTS": {
            "description": "GraalPy unit tests that can access its internals. These tests require open access to GraalPy and Truffle modules.",
            "dependencies": [
                "com.oracle.graal.python.test",
                "com.oracle.graal.python.pegparser.test",
            ],
            "exclude": ["mx:JUNIT"],
            "distDependencies": [
                "GRAALPYTHON",
                "GRAALPYTHON-LAUNCHER",
                "truffle:TRUFFLE_TCK",
                "GRAALPYTHON_INTEGRATION_UNIT_TESTS",
            ],
            "testDistribution": True,
            "maven": False,
            "unittestConfig": "python-internal",
        },

        "GRAALPYTHON_INTEGRATION_UNIT_TESTS": {
            "description": "Python integration tests. These tests access GraalPy only via the GraalVM SDK APIs",
            "dependencies": [
                "com.oracle.graal.python.test.integration",
            ],
            "exclude": ["mx:JUNIT"],
            "distDependencies": [
                "GRAALPYTHON",
                "GRAALPYTHON_RESOURCES",
                "sdk:GRAAL_SDK",
            ],
            "testDistribution": True,
            "maven": False,
        },

        "GRAALPYTHON_BENCH": {
            "description": "java python interop benchmarks",
            "dependencies": ["com.oracle.graal.python.benchmarks"],
            "exclude": ["mx:JMH_1_21"],
            "distDependencies": [
                "GRAALPYTHON",
                "GRAALPYTHON-LAUNCHER",
                # We run the benchmarks with Python home served from resources
                "GRAALPYTHON_RESOURCES",
                "sdk:POLYGLOT",
                "truffle:TRUFFLE_RUNTIME",
            ],
            "testDistribution": True,
            "maven": False,
        },

        "GRAALPYTHON_TCK": {
            "dependencies": [
                "com.oracle.graal.python.tck",
            ],
            "exclude": ["mx:JUNIT"],
            "distDependencies": [
                "sdk:POLYGLOT_TCK",
                "GRAALPYTHON",
                # We run the TCK with Python home served from resources
                "GRAALPYTHON_RESOURCES",
            ],
            "description" : "Truffle TCK provider for GraalPy.",
            "license": "UPL",
            "maven": {
                "groupId": "org.graalvm.python",
                "artifactId": "python-truffle-tck",
                "tag": ["default", "public"],
            },
            "noMavenJavadoc": True,
        },

        # Now come the different resource projects. These all end up bundled
        # together in a Jar, but they each have different extraction targets
        # depending on the platform.

        # The Python standard library. On Windows the Java code will extract
        # this to "/Lib", on Unix to "/lib/python<py_ver:major_minor>/"
        "GRAALPYTHON_LIBPYTHON_RESOURCES": {
            "native": False,
            "platformDependent": False,
            "hashEntry":  "META-INF/resources/libpython.sha256",
            "fileListEntry": "META-INF/resources/libpython.files",
            "type": "dir",
            "description": "GraalVM Python lib-python resources",
            "layout": {
                "./META-INF/resources/libpython/": [
                    "dependency:graalpython:python-lib/*",
                ],
            },
            "maven": False,
        },

        # The GraalPy core library. On Windows the Java code will extract this
        # to "/lib-graalpython", on Unix to "/lib/graalpy<graal_ver:major_minor>/"
        "GRAALPYTHON_LIBGRAALPY_RESOURCES": {
            "native": False,
            "platformDependent": False,
            "hashEntry":  "META-INF/resources/libgraalpy.sha256",
            "fileListEntry": "META-INF/resources/libgraalpy.files",
            "type": "dir",
            "description": "GraalVM Python lib-graalpython resources",
            "layout": {
                "./META-INF/resources/libgraalpy/": [
                    "dependency:graalpython:python-libgraalpy/*",
                ],
            },
            "maven": False,
        },

        "GRAALPYTHON_NI_RESOURCES": {
            "native": False,
            "platformDependent": False,
            "hashEntry":  "META-INF/resources/ni.sha256",
            "fileListEntry": "META-INF/resources/ni.files",
            "type": "dir",
            "description": "GraalVM Python native image resources",
            "layout": {
                "./META-INF/resources/": [
                    "file:mx.graalpython/native-image.properties",
                ],
            },
            "maven": False,
        },

        # The Python headers. These go to "/include" on windows and
        # "/include/python<py_ver:major_minor>" on unix
        "GRAALPYTHON_INCLUDE_RESOURCES": {
            "native": False,
            "platformDependent": False,
            "hashEntry":  "META-INF/resources/include.sha256",
            "fileListEntry": "META-INF/resources/include.files",
            "type": "dir",
            "description": "GraalVM Python header resources",
            "layout": {
                "./META-INF/resources/include/": [
                    "file:graalpython/com.oracle.graal.python.cext/include/*",
                ],
            },
            "maven": False,
        },

        # The native libraries we ship and pyconfig.h. These are platform specific,
        # and even the names of libraries are platform specific. So we already put them
        # in the right folder structure here; pyconfig.h is put into the right
        # "include" directory, the structure must be kept in sync with how
        # GRAALPYTHON_INCLUDE_RESOURCES is deployed
        "GRAALPYTHON_NATIVE_RESOURCES": {
            "native": True,
            "platformDependent": True,
            "hashEntry":  "META-INF/resources/<graalpy_resource_platform>/native.sha256",
            "fileListEntry": "META-INF/resources/<graalpy_resource_platform>/native.files",
            "type": "dir",
            "description": "GraalVM Python platform dependent resources",
            "os_arch": {
                "windows": {
                    "<others>": {
                        "layout": {
                            "./META-INF/resources/<graalpy_resource_platform>/libs/python<py_ver:major_minor_nodot>.lib": "dependency:GRAALPYTHON_NATIVE_LIBS/<graalpy_resource_platform>/python-native.lib",
                            "./META-INF/resources/<graalpy_resource_platform>/lib-graalpython/": [
                                {
                                    "source_type": "dependency",
                                    "dependency": "GRAALPYTHON_NATIVE_LIBS",
                                    "path": "<graalpy_resource_platform>/*",
                                    "exclude": ["python-native.lib"],
                                },
                            ],
                            # CPython 3.13's venv module copies these launcher names directly.
                            "./META-INF/resources/<graalpy_resource_platform>/Lib/venv/scripts/nt/venvlauncher.exe": "dependency:python-venvlauncher",
                            "./META-INF/resources/<graalpy_resource_platform>/Lib/venv/scripts/nt/venvwlauncher.exe": "dependency:python-venvlauncher",
                            "./META-INF/resources/<graalpy_resource_platform>/include/": "dependency:graalpy-pyconfig/<os>-<arch>/<multitarget_libc_selection>/pyconfig.h",
                        },
                    },
                },
                "darwin": {
                    "<others>": {
                        "layout": {
                            "./META-INF/resources/<graalpy_resource_platform>/lib/graalpy<graal_ver:major_minor>/": [
                                "dependency:GRAALPYTHON_NATIVE_LIBS/<graalpy_resource_platform>/*",
                            ],
                            "./META-INF/resources/<graalpy_resource_platform>/lib/python<py_ver:major_minor>/venv/scripts/macos/graalpy": "dependency:python-macos-launcher",
                            "./META-INF/resources/<graalpy_resource_platform>/include/python<py_ver:major_minor><graalpy_abiflags>/": "dependency:graalpy-pyconfig/<os>-<arch>/<multitarget_libc_selection>/pyconfig.h",
                            "./META-INF/resources/<graalpy_resource_platform>/lib/python<py_ver:major_minor>/": "dependency:graalpy-pyconfig/<os>-<arch>/<multitarget_libc_selection>/<graalpy_sysconfigdata>.py",
                        }
                    }
                },
                "<others>": {
                    "<others>": {
                        "layout": {
                            "./META-INF/resources/<graalpy_resource_platform>/lib/graalpy<graal_ver:major_minor>/": [
                                "dependency:GRAALPYTHON_NATIVE_LIBS/<graalpy_resource_platform>/*",
                            ],
                            "./META-INF/resources/<graalpy_resource_platform>/include/python<py_ver:major_minor><graalpy_abiflags>/": "dependency:graalpy-pyconfig/<os>-<arch>/<multitarget_libc_selection>/pyconfig.h",
                            "./META-INF/resources/<graalpy_resource_platform>/lib/python<py_ver:major_minor>/": "dependency:graalpy-pyconfig/<os>-<arch>/<multitarget_libc_selection>/<graalpy_sysconfigdata>.py",
                        },
                    },
                },
            },
            "platforms": [
                "linux-amd64",
                "linux-amd64-musl-swcfi",
                "linux-aarch64",
                "darwin-amd64",
                "darwin-aarch64",
                "windows-amd64",
            ],
            "maven": False,
        },

        # This puts the resources above into their platform specific folders at
        # build time. This is for the usage by mx and the SDK when building
        # standalones. The layouts should be exactly equivalent to what
        # PythonResource.java produces.
        "GRAALPYTHON_GRAALVM_SUPPORT": {
            "native": True,
            "platformDependent": True,
            "fileListPurpose": 'native-image-resources',
            "description": "GraalVM Python support distribution for the GraalVM",
            "platforms": [
                "linux-amd64",
                "linux-aarch64",
                "darwin-amd64",
                "darwin-aarch64",
                "windows-amd64",
            ],
            "os_arch": {
                "windows": {
                    "<others>": {
                        "layout": {
                            "./Lib/": [
                                "dependency:GRAALPYTHON_LIBPYTHON_RESOURCES/META-INF/resources/libpython/*",
                            ],
                            "./lib-graalpython/": [
                                "dependency:GRAALPYTHON_LIBGRAALPY_RESOURCES/META-INF/resources/libgraalpy/*",
                            ],
                            "./include/": [
                                "dependency:GRAALPYTHON_INCLUDE_RESOURCES/META-INF/resources/include/*",
                            ],
                            "./": [
                                "dependency:GRAALPYTHON_NI_RESOURCES/META-INF/resources/native-image.properties",
                                {
                                    "source_type": "dependency",
                                    "dependency": "GRAALPYTHON_NATIVE_RESOURCES",
                                    "path": "META-INF/resources/<graalpy_resource_platform>/*",
                                    "exclude": ["META-INF/resources/<graalpy_resource_platform>/native.sha256", "META-INF/resources/<graalpy_resource_platform>/native.files"],
                                },
                            ],
                        },
                    },
                },
                "<others>": {
                    "<others>": {
                        "layout": {
                            "./lib/python<py_ver:major_minor>/": [
                                "dependency:GRAALPYTHON_LIBPYTHON_RESOURCES/META-INF/resources/libpython/*",
                            ],
                            "./lib/graalpy<graal_ver:major_minor>/": [
                                "dependency:GRAALPYTHON_LIBGRAALPY_RESOURCES/META-INF/resources/libgraalpy/*",
                            ],
                            "./include/python<py_ver:major_minor><graalpy_abiflags>/": [
                                "dependency:GRAALPYTHON_INCLUDE_RESOURCES/META-INF/resources/include/*",
                            ],
                            "./": [
                                "dependency:GRAALPYTHON_NI_RESOURCES/META-INF/resources/native-image.properties",
                                {
                                    "source_type": "dependency",
                                    "dependency": "GRAALPYTHON_NATIVE_RESOURCES",
                                    "path": "META-INF/resources/<graalpy_resource_platform>/*",
                                    "exclude": ["META-INF/resources/<graalpy_resource_platform>/native.sha256", "META-INF/resources/<graalpy_resource_platform>/native.files"],
                                },
                            ],
                        },
                    },
                },
            },
            "maven": False,
        },

        "GRAALPY_VIRTUALENV_SEEDER": {
            "native": True, # so it produces a tar, not a jar file
            "platformDependent": False,
            "description": "graalpy-virtualenv-seeder plugin sources usable to be installed into other interpreters",
            "layout": {
                "graalpy_virtualenv_seeder": "file:graalpy_virtualenv_seeder",
            },
            "maven": False,
        },

        "GRAALPYTHON_GRAALVM_DOCS": {
            "native": True,
            "description": "GraalVM Python documentation files for the GraalVM",
            "layout": {
                "README_GRAALPY.md": "file:README.md",
                "./": "file:docs",
            },
            "maven": False,
        },

        "GRAALPYTHON_GRAALVM_LICENSES": {
            "native": True,
            "platformDependent": True,
            "fileListPurpose": 'native-image-resources',
            "description": "GraalVM Python support distribution for the GraalVM license files",
            "layout": {
                "LICENSE_GRAALPY.txt": "file:LICENSE.txt",
                "THIRD_PARTY_LICENSE_GRAALPY.txt": "file:THIRD_PARTY_LICENSE.txt",
            },
            "maven": False,
        },

        "GRAALPY_STANDALONE_DEPENDENCIES": {
            "description": "GraalPy standalone dependencies",
            "class": "DynamicPOMDistribution",
            "distDependencies": [
                "graalpython:GRAALPYTHON-LAUNCHER",
                "graalpython:GRAALPYTHON",
                "sdk:TOOLS_FOR_STANDALONE",
            ],
            "dynamicDistDependencies": "graalpy_standalone_deps",
            "maven": False,
        },

        "GRAALPY_STANDALONE_COMMON": {
            "description": "Common base layout for Native and JVM standalones",
            "type": "dir",
            "platformDependent": True,
            "platforms": "local",
            "layout": {
                "./": [
                    "extracted-dependency:GRAALPYTHON_GRAALVM_SUPPORT",
                    "extracted-dependency:GRAALPYTHON_GRAALVM_DOCS",
                    "extracted-dependency:GRAALPY_VIRTUALENV_SEEDER",
                    "dependency:graalpy_licenses/*",
                ],
                "bin/<exe:graalpy>": "dependency:graalpy_thin_launcher/<os>-<arch>/<multitarget_libc_selection>/<exe:graalpy_thin_launcher>",
                "bin/<exe:python>": "dependency:graalpy_thin_launcher/<os>-<arch>/<multitarget_libc_selection>/<exe:graalpy_thin_launcher>",
                "bin/<exe:python3>": "dependency:graalpy_thin_launcher/<os>-<arch>/<multitarget_libc_selection>/<exe:graalpy_thin_launcher>",
                "bin/<exe:graalpy-config>": "dependency:graalpy_thin_launcher/<os>-<arch>/<multitarget_libc_selection>/<exe:graalpy_thin_launcher>",
                "libexec/<exe:graalpy-polyglot-get>": "dependency:graalpy_thin_launcher/<os>-<arch>/<multitarget_libc_selection>/<exe:graalpy_thin_launcher>",
                "release": "dependency:sdk:STANDALONE_JAVA_HOME/release",
            },
        },

        "GRAALPY_GRAALOS_STANDALONE_PAYLOAD": {
            "description": "GraalOS runtime and generated support files for the GraalPy GraalOS standalone",
            "type": "dir",
            "defaultBuild": False,
            "platformDependent": True,
            "platforms": "local",
            "layout": {
                "./": [
                    "dependency:graalpy_graalos_standalone_payload/*",
                ],
            },
        },

        "GRAALPY_NATIVE_STANDALONE": {
            "description": "GraalPy Native standalone",
            "type": "dir",
            "platformDependent": True,
            "platforms": "local",
            "layout": {
                "./": [
                    "dependency:GRAALPY_STANDALONE_COMMON/*",
                ],
                "lib/": "dependency:libpythonvm",
            },
        },

        "GRAALPY_NATIVE_GRAALOS_STANDALONE": {
            "description": "GraalPy GraalOS standalone",
            "type": "dir",
            "defaultBuild": False,
            "platformDependent": True,
            "platforms": "local",
            "layout": {
                "./": [
                    "dependency:GRAALPY_NATIVE_STANDALONE/*",
                    "dependency:GRAALPY_GRAALOS_STANDALONE_PAYLOAD/*",
                ],
                "lib/graalos/native-bin/": "dependency:GRAALPY_NATIVE_STANDALONE/bin/*",
            },
        },

        "GRAALPY_JVM_STANDALONE": {
            "description": "GraalPy JVM standalone",
            "type": "dir",
            "platformDependent": True,
            "platforms": "local",
            "layout": {
                "./": [
                    "dependency:GRAALPY_STANDALONE_COMMON/*",
                ],
                "jvm/": {
                    "source_type": "dependency",
                    "dependency": "sdk:STANDALONE_JAVA_HOME",
                    "path": "*",
                    "exclude": [
                        # Native Image-related
                        "bin/native-image*",
                        "lib/static",
                        "lib/svm",
                        "lib/<lib:native-image-agent>",
                        "lib/<lib:native-image-diagnostics-agent>",
                        # Unnecessary and big
                        "lib/src.zip",
                        "jmods",
                    ],
                },
                "jvmlibs/": [
                    "extracted-dependency:truffle:TRUFFLE_ATTACH_GRAALVM_SUPPORT",
                ],
                "modules/": [
                    "classpath-dependencies:GRAALPY_STANDALONE_DEPENDENCIES",
                ],
            },
        },

        "GRAALPYTHON_POLYBENCH_BENCHMARKS": {
            "description": "Distribution for GraalPython polybench benchmarks",
            "layout": {
                # Interpreter benchmarks
                "./interpreter/": [
                    # Batch 1
                    "file:benchmarks/interpreter/*.py",
                    # Batch 2
                    "file:graalpython/com.oracle.graal.python.benchmarks/python/micro/arith-binop.py",
                    "file:graalpython/com.oracle.graal.python.benchmarks/python/micro/arith-modulo-sized.py",
                    "file:graalpython/com.oracle.graal.python.benchmarks/python/micro/attribute-access.py",
                    "file:graalpython/com.oracle.graal.python.benchmarks/python/micro/attribute-access-polymorphic.py",
                    "file:graalpython/com.oracle.graal.python.benchmarks/python/micro/attribute-access-super.py",
                    "file:graalpython/com.oracle.graal.python.benchmarks/python/micro/attribute-bool.py",
                    "file:graalpython/com.oracle.graal.python.benchmarks/python/micro/boolean-logic-sized.py",
                    "file:graalpython/com.oracle.graal.python.benchmarks/python/micro/builtin-len.py",
                    "file:graalpython/com.oracle.graal.python.benchmarks/python/micro/builtin-len-tuple-sized.py",
                    "file:graalpython/com.oracle.graal.python.benchmarks/python/micro/call-classmethod-sized.py",
                    "file:graalpython/com.oracle.graal.python.benchmarks/python/micro/call-method-polymorphic.py",
                    "file:graalpython/com.oracle.graal.python.benchmarks/python/micro/bytecode-benchmark.py",
                    "file:graalpython/com.oracle.graal.python.benchmarks/python/micro/for-range.py",
                    "file:graalpython/com.oracle.graal.python.benchmarks/python/micro/generate-functions-sized.py",
                    # Batch 3
                    "file:graalpython/com.oracle.graal.python.benchmarks/python/micro/c-arith-binop.py",
                    "file:graalpython/com.oracle.graal.python.benchmarks/python/micro/c-arith-binop2.py",
                    "file:graalpython/com.oracle.graal.python.benchmarks/python/micro/c-call-classmethod.py",
                    "file:graalpython/com.oracle.graal.python.benchmarks/python/micro/c-call-method-int-float.py",
                    "file:graalpython/com.oracle.graal.python.benchmarks/python/micro/c-call-method.py",
                    "file:graalpython/com.oracle.graal.python.benchmarks/python/micro/c-instantiate-large.py",
                    "file:graalpython/com.oracle.graal.python.benchmarks/python/micro/c-issubtype-monorphic.py",
                    "file:graalpython/com.oracle.graal.python.benchmarks/python/micro/c-issubtype-polymorphic.py",
                    "file:graalpython/com.oracle.graal.python.benchmarks/python/micro/c-list-iterating-obj.py",
                    "file:graalpython/com.oracle.graal.python.benchmarks/python/micro/c-magic-bool.py",
                    "file:graalpython/com.oracle.graal.python.benchmarks/python/micro/c-magic-iter.py",
                    "file:graalpython/com.oracle.graal.python.benchmarks/python/micro/c-member-access.py",
                    # Batch 4 (pyperformance)
                    "file:graalpython/com.oracle.graal.python.benchmarks/python/micro/pyperformance/bm_pathlib.py",
                    "file:graalpython/com.oracle.graal.python.benchmarks/python/micro/pyperformance/bm_pickle.py",
                    "file:graalpython/com.oracle.graal.python.benchmarks/python/micro/pyperformance/bm_richards.py",
                    "file:graalpython/com.oracle.graal.python.benchmarks/python/micro/pyperformance/chaos.py",
                    "file:graalpython/com.oracle.graal.python.benchmarks/python/micro/pyperformance/fannkuch.py",
                    "file:graalpython/com.oracle.graal.python.benchmarks/python/micro/pyperformance/float.py",
                    "file:graalpython/com.oracle.graal.python.benchmarks/python/micro/pyperformance/go.py",
                    "file:graalpython/com.oracle.graal.python.benchmarks/python/micro/pyperformance/hexiom.py",
                    "file:graalpython/com.oracle.graal.python.benchmarks/python/micro/pyperformance/json_dumps.py",
                    "file:graalpython/com.oracle.graal.python.benchmarks/python/micro/pyperformance/json_loads.py",
                    "file:graalpython/com.oracle.graal.python.benchmarks/python/micro/pyperformance/meteor_contest.py",
                    "file:graalpython/com.oracle.graal.python.benchmarks/python/micro/pyperformance/nbody.py",
                    "file:graalpython/com.oracle.graal.python.benchmarks/python/micro/pyperformance/nqueens.py",
                    "file:graalpython/com.oracle.graal.python.benchmarks/python/micro/pyperformance/pickle_dict.py",
                    "file:graalpython/com.oracle.graal.python.benchmarks/python/micro/pyperformance/pickle_list.py",
                    "file:graalpython/com.oracle.graal.python.benchmarks/python/micro/pyperformance/pidigits.py",
                    "file:graalpython/com.oracle.graal.python.benchmarks/python/micro/pyperformance/pyflate.py",
                    "file:graalpython/com.oracle.graal.python.benchmarks/python/micro/pyperformance/regex_compile.py",
                    "file:graalpython/com.oracle.graal.python.benchmarks/python/micro/pyperformance/regex_dna.py",
                    "file:graalpython/com.oracle.graal.python.benchmarks/python/micro/pyperformance/regex_effbot.py",
                    "file:graalpython/com.oracle.graal.python.benchmarks/python/micro/pyperformance/regex_v8.py",
                    "file:graalpython/com.oracle.graal.python.benchmarks/python/micro/pyperformance/scimark.py",
                    "file:graalpython/com.oracle.graal.python.benchmarks/python/micro/pyperformance/spectral_norm.py",
                    "file:graalpython/com.oracle.graal.python.benchmarks/python/micro/pyperformance/telco.py",
                    "file:graalpython/com.oracle.graal.python.benchmarks/python/micro/pyperformance/unpack_sequence.py",
                    "file:graalpython/com.oracle.graal.python.benchmarks/python/micro/pyperformance/unpickle_list.py",
                    "file:graalpython/com.oracle.graal.python.benchmarks/python/micro/pyperformance/unpickle.py",
                ],
                "./numpy/": [
                    # Batch 5 (numpy)
                    "file:graalpython/com.oracle.graal.python.benchmarks/python/micro/numpy/bench_core.Core.time_array_1.py",
                    "file:graalpython/com.oracle.graal.python.benchmarks/python/micro/numpy/bench_core.Core.time_array_empty.py",
                    "file:graalpython/com.oracle.graal.python.benchmarks/python/micro/numpy/bench_core.Core.time_arange_100.py",
                    "file:graalpython/com.oracle.graal.python.benchmarks/python/micro/numpy/bench_core.Core.time_array_float64_l1000.py",
                    "file:graalpython/com.oracle.graal.python.benchmarks/python/micro/numpy/bench_core.Core.time_array_float_l1000.py",
                    "file:graalpython/com.oracle.graal.python.benchmarks/python/micro/numpy/bench_core.Core.time_array_float_l1000_dtype.py",
                    "file:graalpython/com.oracle.graal.python.benchmarks/python/micro/numpy/bench_core.Core.time_array_int_l1000.py",
                    "file:graalpython/com.oracle.graal.python.benchmarks/python/micro/numpy/bench_core.Core.time_array_l.py",
                    "file:graalpython/com.oracle.graal.python.benchmarks/python/micro/numpy/bench_core.Core.time_array_l1.py",
                    "file:graalpython/com.oracle.graal.python.benchmarks/python/micro/numpy/bench_core.Core.time_array_l100.py",
                    "file:graalpython/com.oracle.graal.python.benchmarks/python/micro/numpy/bench_core.Core.time_array_l_view.py",
                    "file:graalpython/com.oracle.graal.python.benchmarks/python/micro/numpy/bench_core.Core.time_can_cast.py",
                    "file:graalpython/com.oracle.graal.python.benchmarks/python/micro/numpy/bench_core.Core.time_can_cast_same_kind.py",
                    "file:graalpython/com.oracle.graal.python.benchmarks/python/micro/numpy/bench_core.Core.time_diag_l100.py",
                    "file:graalpython/com.oracle.graal.python.benchmarks/python/micro/numpy/bench_core.Core.time_diagflat_l100.py",
                    "file:graalpython/com.oracle.graal.python.benchmarks/python/micro/numpy/bench_core.Core.time_diagflat_l50_l50.py",
                    "file:graalpython/com.oracle.graal.python.benchmarks/python/micro/numpy/bench_core.Core.time_dstack_l.py",
                    "file:graalpython/com.oracle.graal.python.benchmarks/python/micro/numpy/bench_core.Core.time_empty_100.py",
                    "file:graalpython/com.oracle.graal.python.benchmarks/python/micro/numpy/bench_core.Core.time_empty_like.py",
                    "file:graalpython/com.oracle.graal.python.benchmarks/python/micro/numpy/bench_core.Core.time_eye_100.py",
                    "file:graalpython/com.oracle.graal.python.benchmarks/python/micro/numpy/bench_core.Core.time_eye_3000.py",
                    "file:graalpython/com.oracle.graal.python.benchmarks/python/micro/numpy/bench_core.Core.time_hstack_l.py",
                    "file:graalpython/com.oracle.graal.python.benchmarks/python/micro/numpy/bench_core.Core.time_identity_100.py",
                    "file:graalpython/com.oracle.graal.python.benchmarks/python/micro/numpy/bench_core.Core.time_identity_3000.py",
                    "file:graalpython/com.oracle.graal.python.benchmarks/python/micro/numpy/bench_core.Core.time_ones_100.py",
                    "file:graalpython/com.oracle.graal.python.benchmarks/python/micro/numpy/bench_core.Core.time_tril_indices_500.py",
                    "file:graalpython/com.oracle.graal.python.benchmarks/python/micro/numpy/bench_core.Core.time_tril_l10x10.py",
                    "file:graalpython/com.oracle.graal.python.benchmarks/python/micro/numpy/bench_core.Core.time_triu_indices_500.py",
                    "file:graalpython/com.oracle.graal.python.benchmarks/python/micro/numpy/bench_core.Core.time_triu_l10x10.py",
                    "file:graalpython/com.oracle.graal.python.benchmarks/python/micro/numpy/bench_core.Core.time_vstack_l.py",
                    "file:graalpython/com.oracle.graal.python.benchmarks/python/micro/numpy/bench_core.Core.time_zeros_100.py",
                    "file:graalpython/com.oracle.graal.python.benchmarks/python/micro/numpy/bench_core.CorrConv.time_convolve.py",
                    "file:graalpython/com.oracle.graal.python.benchmarks/python/micro/numpy/bench_core.CorrConv.time_correlate.py",
                    "file:graalpython/com.oracle.graal.python.benchmarks/python/micro/numpy/bench_core.CountNonzero.time_count_nonzero.py",
                    "file:graalpython/com.oracle.graal.python.benchmarks/python/micro/numpy/bench_core.CountNonzero.time_count_nonzero_axis.py",
                    "file:graalpython/com.oracle.graal.python.benchmarks/python/micro/numpy/bench_core.CountNonzero.time_count_nonzero_multi_axis.py",
                    "file:graalpython/com.oracle.graal.python.benchmarks/python/micro/numpy/bench_core.Indices.time_indices.py",
                    "file:graalpython/com.oracle.graal.python.benchmarks/python/micro/numpy/bench_core.PackBits.time_packbits.py",
                    "file:graalpython/com.oracle.graal.python.benchmarks/python/micro/numpy/bench_core.PackBits.time_packbits_axis0.py",
                    "file:graalpython/com.oracle.graal.python.benchmarks/python/micro/numpy/bench_core.PackBits.time_packbits_axis1.py",
                    "file:graalpython/com.oracle.graal.python.benchmarks/python/micro/numpy/bench_core.PackBits.time_packbits_little.py",
                    "file:graalpython/com.oracle.graal.python.benchmarks/python/micro/numpy/bench_core.StatsMethods.time_max.py",
                    "file:graalpython/com.oracle.graal.python.benchmarks/python/micro/numpy/bench_core.StatsMethods.time_mean.py",
                    "file:graalpython/com.oracle.graal.python.benchmarks/python/micro/numpy/bench_core.StatsMethods.time_min.py",
                    "file:graalpython/com.oracle.graal.python.benchmarks/python/micro/numpy/bench_core.StatsMethods.time_prod.py",
                    "file:graalpython/com.oracle.graal.python.benchmarks/python/micro/numpy/bench_core.StatsMethods.time_std.py",
                    "file:graalpython/com.oracle.graal.python.benchmarks/python/micro/numpy/bench_core.StatsMethods.time_sum.py",
                    "file:graalpython/com.oracle.graal.python.benchmarks/python/micro/numpy/bench_core.StatsMethods.time_var.py",
                    "file:graalpython/com.oracle.graal.python.benchmarks/python/micro/numpy/bench_core.Temporaries.time_large.py",
                    "file:graalpython/com.oracle.graal.python.benchmarks/python/micro/numpy/bench_core.Temporaries.time_large2.py",
                    "file:graalpython/com.oracle.graal.python.benchmarks/python/micro/numpy/bench_core.Temporaries.time_mid.py",
                    "file:graalpython/com.oracle.graal.python.benchmarks/python/micro/numpy/bench_core.Temporaries.time_mid2.py",
                    "file:graalpython/com.oracle.graal.python.benchmarks/python/micro/numpy/bench_core.UnpackBits.time_unpackbits.py",
                    "file:graalpython/com.oracle.graal.python.benchmarks/python/micro/numpy/bench_core.UnpackBits.time_unpackbits_axis0.py",
                    "file:graalpython/com.oracle.graal.python.benchmarks/python/micro/numpy/bench_core.UnpackBits.time_unpackbits_axis1.py",
                    "file:graalpython/com.oracle.graal.python.benchmarks/python/micro/numpy/bench_core.UnpackBits.time_unpackbits_axis1_little.py",
                    "file:graalpython/com.oracle.graal.python.benchmarks/python/micro/numpy/bench_core.UnpackBits.time_unpackbits_little.py",
                ],
                # Interpreter supporting infra
                "./interpreter/harness.py": [
                    "file:graalpython/com.oracle.graal.python.benchmarks/python/harness.py",
                ],
                "./interpreter/tests/": [
                    "file:graalpython/com.oracle.graal.python.test/src/tests/__init__.py",
                ],
                "./interpreter/data/": [
                    "file:graalpython/com.oracle.graal.python.benchmarks/python/micro/pyperformance/data/interpreter.tar.bz2",
                    "file:graalpython/com.oracle.graal.python.benchmarks/python/micro/pyperformance/data/telco-bench.b",
                ],
                "./numpy/bench_core.py": [
                    "file:graalpython/com.oracle.graal.python.benchmarks/python/micro/numpy/bench_core.py",
                ],
                "./numpy/common.py": [
                    "file:graalpython/com.oracle.graal.python.benchmarks/python/micro/numpy/common.py",
                ],
                "./peak/": [
                    "file:graalpython/com.oracle.graal.python.benchmarks/python/peak/*.py",
                ],
                # Warmup benchmarks
                "./warmup/": [
                    "file:benchmarks/warmup/*.py",
                    "dependency:GRAALPYTHON_PYFLATE_BENCHMARK_RESOURCE",
                ],
                "./warmup/matplotlib/": [
                    "file:graalpython/com.oracle.graal.python.benchmarks/python/matplotlib/*.py",
                ],
                "./warmup/import/": [
                    "file:graalpython/com.oracle.graal.python.benchmarks/python/warmup/import/*.py",
                ],
            },
        },

        "GRAALPY_NATIVE_STANDALONE_RELEASE_ARCHIVE": {
            "class": "DeliverableStandaloneArchive",
            "platformDependent": True,
            "standalone_dist": "GRAALPY_NATIVE_STANDALONE",
            "community_archive_name": "graalpy-community<py_ver:major_minor>",
            "enterprise_archive_name": "graalpy<py_ver:major_minor>",
            "language_id": "python",
        },

        "GRAALPY_JVM_STANDALONE_RELEASE_ARCHIVE": {
            "class": "DeliverableStandaloneArchive",
            "deploy": False,
            "platformDependent": True,
            "standalone_dist": "GRAALPY_JVM_STANDALONE",
            "community_archive_name": "graalpy-community-jvm",
            "enterprise_archive_name": "graalpy-jvm",
            "language_id": "python",
        },

        "GRAALPY_GRAALOS_STANDALONE_RELEASE_ARCHIVE": {
            "class": "DeliverableStandaloneArchive",
            "deploy": False,
            "defaultBuild": False,
            "platformDependent": True,
            "standalone_dist": "GRAALPY_NATIVE_GRAALOS_STANDALONE",
            "community_archive_name": "graalpy-community-graalos<py_ver:major_minor>",
            "enterprise_archive_name": "graalpy-graalos<py_ver:major_minor>",
            "language_id": "python",
        },
    },
}
