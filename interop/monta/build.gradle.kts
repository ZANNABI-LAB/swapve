plugins {
    kotlin("jvm") version "2.5.0"
    application
}

repositories {
    mavenCentral()
    // monta 는 JitPack 으로만 배포한다. 이 저장소에서는 그 그룹만 받는다.
    exclusiveContent {
        forRepository { maven("https://jitpack.io") }
        filter { includeGroup("com.github.monta-app.library-ocpp") }
    }
}

val montaVersion = "v4.0.0"

dependencies {
    implementation("com.github.monta-app.library-ocpp:ocpp-core:$montaVersion")
    implementation("com.github.monta-app.library-ocpp:ocpp-v21:$montaVersion")

    implementation(platform("io.ktor:ktor-bom:3.6.2"))
    implementation("io.ktor:ktor-server-netty")
    implementation("io.ktor:ktor-server-websockets")
}

kotlin {
    jvmToolchain(25)
}

application {
    mainClass.set("dev.swapve.interop.monta.MontaCsmsKt")
}
