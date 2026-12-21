# Third-party software in the kumahon desktop app

kumahon is free software under the GNU GPL v3 (see LICENSE.txt). The Windows installer also contains the programs and
libraries below, each under its own licence. Full licence texts that are not GPL v3 or Apache 2.0 are in the
`licences` folder next to this file.

| Component | What it does here | Licence | Source |
|---|---|---|---|
| Java runtime (OpenJDK, packaged by jpackage) | runs the app | GPL v2 with the Classpath Exception (texts in runtime\legal) | https://openjdk.org |
| Kotlin standard library, kotlinx.coroutines, kotlinx.serialization, kotlinx.datetime, atomicfu | language runtime | Apache 2.0 | https://github.com/JetBrains/kotlin, https://github.com/Kotlin |
| Compose Multiplatform, Skiko, AndroidX runtime/lifecycle/savedstate/collection/annotation/navigationevent | user interface | Apache 2.0 | https://github.com/JetBrains/compose-multiplatform |
| JetBrains Runtime API (jbr-api), JetBrains annotations | runtime helpers | Apache 2.0 | https://github.com/JetBrains |
| JSpecify annotations, Error Prone annotations | annotations | Apache 2.0 | https://jspecify.dev, https://errorprone.info |
| JCEF via jcefmaven (me.friwi), Chromium Embedded Framework, Chromium | Hachidori popup (embedded browser) | BSD 3-clause (JCEF, CEF); Chromium: BSD and other open-source licences listed in its credits | https://github.com/jcefmaven/jcefmaven, https://bitbucket.org/chromiumembedded |
| JOGL (jogl-all) | drawing for the browser's hidden background page | BSD 2-clause and BSD 3-clause; parts under SGI Free Software License B 2.0 and Apache 2.0. The Typecast font code (Apache 1.1) is removed from the jar in this app (licences\jogl-LICENSE.txt) | https://jogamp.org |
| GlueGen runtime (gluegen-rt) | native glue for JOGL | BSD 2-clause and BSD 3-clause; the BSD 4-clause CGRAM parser is build-time only and not in this app (licences\gluegen-LICENSE.txt) | https://jogamp.org |
| Hachidori (fork of Yomitan) | dictionary popup | GPL v3 | https://github.com/Pedrubik2000/hachidori |
| hoshidicts | dictionary engine (hachidori_native.dll) | GPL v3 | https://github.com/Pedrubik2000/hoshidicts |
| xxHash | hashing in hoshidicts | BSD 2-clause | https://github.com/Cyan4973/xxHash |
| Zstandard | compression in hoshidicts | BSD 3-clause | https://github.com/facebook/zstd |
| libarchive | opening .cbz / .zip / .rar volumes (archive.dll) | BSD 2-clause (licences\libarchive-COPYING.txt) | https://www.libarchive.org |
| zlib | reading compressed .zip volumes (inside archive.dll) | zlib licence (licences\zlib-LICENSE.txt) | https://zlib.net |
| KumaHub | cards, sync, word splitter | GPL v3 | https://github.com/Pedrubik2000/kumahub |
| JNA | native calls | Apache 2.0 (or LGPL 2.1) (licences\jna-*.txt) | https://github.com/java-native-access/jna |
| Sudachi, jdartsclone | Japanese word splitting | Apache 2.0 | https://github.com/WorksApplications/Sudachi |
| javax.json 1.1.4 (Glassfish), used by Sudachi | JSON | CDDL 1.1 or GPL v2 with the Classpath Exception; used here under GPL v2 with the Classpath Exception (licences\javax.json-LICENSE.txt) | https://github.com/javaee/jsonp |
| SQLite JDBC (xerial), SQLite | reading places and settings | Apache 2.0; SQLite is public domain | https://github.com/xerial/sqlite-jdbc |
| JSON-Java (org.json) | JSON | Public domain (since 2024 releases) | https://github.com/stleary/JSON-java |
| Gson | JSON | Apache 2.0 | https://github.com/google/gson |
| OkHttp, Okio | HTTP | Apache 2.0 | https://github.com/square/okhttp |
| java-nat-sort | natural sort of file names | Apache 2.0 | https://github.com/gpanther/java-nat-sort |
| Apache Commons Compress, IO, Lang, Codec | archives and helpers | Apache 2.0 | https://commons.apache.org |
| Inter (font) | menu text | SIL Open Font License 1.1 (licences\Inter-OFL.txt) | https://rsms.me/inter |
| Phosphor Icons (icon paths) | icons | MIT (licences\phosphor-MIT.txt) | https://github.com/phosphor-icons/core |
| Yomitan language data (hachidori\ja) | Japanese deinflection rules | GPL v3 | https://github.com/Pedrubik2000/hachidori |

Downloaded on first use, not inside the installer: the JCEF/Chromium browser bundle (same licences as above).
