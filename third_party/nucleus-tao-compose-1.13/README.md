# Nucleus Tao for Compose 1.13

The backport applies to `dev.nucleusframework:nucleus.decorated-window-tao:2.5.18`. Its [published source archive](https://repo.maven.apache.org/maven2/dev/nucleusframework/nucleus.decorated-window-tao/2.5.18/nucleus.decorated-window-tao-2.5.18-sources.jar) has SHA-256 `07d108fdbccd8778ef595c379d20c01403379df24e7b91350d1e9afde011cb1a`. The original [runtime archive](https://repo.maven.apache.org/maven2/dev/nucleusframework/nucleus.decorated-window-tao/2.5.18/nucleus.decorated-window-tao-2.5.18.jar) has SHA-256 `762357b549391fe08220dafb79f103a1f6700f175bd6b419e4f51166acb3c5fe`.

[Upstream Nucleus change #934](https://github.com/NucleusFramework/Nucleus/pull/934), merged at `2f601f42819dd9b9673f8c0cab34218553da3c44`, supplies the Compose backend registration, application-scope graphics cache default, and per-scene clipboard and URI ownership. The 2.5.18 backport recompiles the existing RectManager thread guard, its platform context delegation, and drag and drop against the new Compose ABI. The old Tao hosts still call the same nullable outbound drag method at the JVM level.

The Gradle build verifies both Maven artifacts, extracts six Kotlin files, and applies `compose-1.13.patch` with Git. It compiles those files and the backend helper against Compose 1.13, then replaces their class families in the runtime JAR. The original Kotlin module mapping, service registrations, native libraries and GraalVM metadata stay in the derived archive. The `:decorated-window-tao` Gradle project name retains Nucleus's macOS first-thread detection.

The upstream Nucleus source is licensed under [MIT](LICENSE). The runtime archive carries the licenses and notices for its native components.
