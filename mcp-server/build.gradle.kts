// AI 도구가 부르는 MCP 서버 — stdio 로 말한다.
//
// 의존 방향은 mcp-server → station-sim → (ocpp-core, swap-domain) 한 방향이다. `csms` 에는 기대지
// 않는다 — 이 서버가 시험하는 것은 남의 CSMS 이고, 우리 CSMS 는 그 남 가운데 하나일 뿐이다.

plugins {
    application
}

dependencies {
    // 공식 Kotlin SDK. Ktor 서버 모듈을 함께 끌고 오지만 stdio 만 쓴다.
    implementation(libs.mcp.kotlin.server)

    implementation(project(":station-sim"))
    implementation(project(":ocpp-core"))
    implementation(project(":swap-domain"))

    // SDK 의 로깅(kotlin-logging → SLF4J)과 스키마 검증기의 SLF4J 경고를 끈다. stdio 서버에서는 표준
    // 출력이 프로토콜 통로라, 바인딩이 표준 출력에 한 줄만 써도 클라이언트가 끊는다.
    runtimeOnly(libs.slf4j.nop)
}

application {
    mainClass.set("dev.swapve.mcp.SwapveMcpServer")
    applicationName = "swapve-mcp"
}

// initialize 응답의 serverInfo.version 이 이 값을 읽는다. 없으면 "dev" 로 나간다.
//
// Main-Class 와 Class-Path 는 `java -jar lib/mcp-server-<version>.jar` 하나로 서버가 뜨게 한다.
// MCPB 번들(`mcpbBundle`)은 플랫폼마다 다른 시작 스크립트(.bat 과 셸) 대신 이 한 줄을 쓴다 —
// MCPB 클라이언트는 실행 파일 이름에 Windows 에서 .exe 를 붙이므로 .bat 을 가리킬 수 없다.
tasks.jar {
    val runtimeJars = configurations.runtimeClasspath
    manifest {
        attributes("Implementation-Version" to project.version)
        attributes("Main-Class" to "dev.swapve.mcp.SwapveMcpServer")
        attributes(mapOf("Class-Path" to runtimeJars.map { files -> files.joinToString(" ") { it.name } }))
    }
}

/**
 * 이 모듈이 지켜야 할 두 가지를 빌드가 확인한다.
 *
 * - **표준 출력은 프로토콜 통로다.** main 소스에 `println` 이나 `System.out` 이 한 줄이라도 생기면
 *   클라이언트가 JSON 이 아닌 줄을 받고 끊는다. 유일한 예외는 그 통로를 붙잡아 두는 한 줄이다.
 * - **`csms` 에 기대지 않는다.** 이 서버는 남의 CSMS 를 시험한다 — 우리 CSMS 코드를 끌어오면
 *   시험 도구와 시험 대상이 한 프로세스에 섞인다.
 */
val checkStdoutAndDependencies = tasks.register("checkStdoutAndDependencies") {
    val compileClasspath = configurations.named("compileClasspath")
    val mainSources = layout.projectDirectory.dir("src/main/kotlin").asFileTree.matching { include("**/*.kt") }
    val forbidden = listOf("println(", "print(", "System.out")
    val allowedLine = "val protocolOut = System.out"

    inputs.files(mainSources)

    doLast {
        val csms = compileClasspath.get().resolvedConfiguration.resolvedArtifacts
            .map { it.moduleVersion.id.name }
            .filter { it == "csms" }
        check(csms.isEmpty()) { "mcp-server 가 csms 에 기댄다 — 시험 도구는 시험 대상과 섞이지 않는다" }

        val offending = mainSources.files.sorted().flatMap { file ->
            file.readLines().withIndex()
                .filterNot { (_, line) -> line.trim().let { it.startsWith("//") || it.startsWith("*") || it == allowedLine } }
                .filter { (_, line) -> forbidden.any { it in line } }
                .map { (index, line) -> "${file.name}:${index + 1}: ${line.trim()}" }
        }
        check(offending.isEmpty()) {
            "mcp-server 의 표준 출력은 MCP 프로토콜 통로다 — 다른 출력은 결과에 싣거나 표준 오류로 보낸다:\n" +
                offending.joinToString("\n")
        }
    }
}

tasks.named("check") { dependsOn(checkStdoutAndDependencies) }
