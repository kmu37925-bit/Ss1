// Security floors for the AGP 8.13.2 / Gradle 8.13 build-tool classpath only.
// Keep related Netty, protobuf and Bouncy Castle modules aligned. These versions
// are not application implementation dependencies. Re-audit when changing AGP.
buildscript {
    configurations.named("classpath") {
        resolutionStrategy.force(
            "com.google.guava:guava:33.7.2-jre",
            "com.google.protobuf:protobuf-java:3.25.5",
            "com.google.protobuf:protobuf-java-util:3.25.5",
            "commons-io:commons-io:2.22.0",
            "org.apache.commons:commons-compress:1.28.0",
            "org.bitbucket.b_c:jose4j:0.9.6",
            "org.jdom:jdom2:2.0.6.1",
            "org.bouncycastle:bcpkix-jdk18on:1.85",
            "org.bouncycastle:bcprov-jdk18on:1.85",
            "org.bouncycastle:bcutil-jdk18on:1.85",
            "io.netty:netty-buffer:4.1.142.Final",
            "io.netty:netty-codec:4.1.142.Final",
            "io.netty:netty-codec-http:4.1.142.Final",
            "io.netty:netty-codec-http2:4.1.142.Final",
            "io.netty:netty-codec-socks:4.1.142.Final",
            "io.netty:netty-common:4.1.142.Final",
            "io.netty:netty-handler:4.1.142.Final",
            "io.netty:netty-handler-proxy:4.1.142.Final",
            "io.netty:netty-resolver:4.1.142.Final",
            "io.netty:netty-transport:4.1.142.Final",
            "io.netty:netty-transport-native-unix-common:4.1.142.Final"
        )
    }
}

plugins {
    id("com.android.application") version "8.13.2" apply false
    id("org.jetbrains.kotlin.android") version "2.4.21" apply false
    id("org.jetbrains.kotlin.plugin.compose") version "2.4.21" apply false
    id("com.google.devtools.ksp") version "2.3.16" apply false
    id("com.google.dagger.hilt.android") version "2.57.2" apply false
}
