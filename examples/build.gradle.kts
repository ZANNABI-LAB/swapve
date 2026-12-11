// 읽고 복사하라고 둔 예제. README 의 "What using it looks like" 를 **실제로 돌아가는 프로그램**으로
// 붙든다 — 산문 속 코드는 API 가 바뀌어도 아무도 모르게 낡지만, 여기 것은 `check` 가 컴파일하고
// 실행하므로 낡으면 빌드가 빨개진다. 각 예제는 기대와 다르면 `check(...)` 로 실패한다.
//
// 라이브러리 소비자와 같은 자리에 서도록 배포 모듈 두 개에만 의존한다.

dependencies {
    implementation(project(":ocpp-core"))
    implementation(project(":swap-domain"))
    runtimeOnly(libs.slf4j.nop)
}

val examples = mapOf(
    "runSessionExample" to "dev.swapve.examples.SessionExampleKt",
    "runSwapDomainExample" to "dev.swapve.examples.SwapDomainExampleKt",
    "runJavaSessionExample" to "dev.swapve.examples.JavaSessionExample",
    "runFileEventLogExample" to "dev.swapve.examples.FileEventLogExampleKt",
    "runJavaValidationExample" to "dev.swapve.examples.JavaValidationExample",
)

val runExamples = tasks.register("runExamples") {
    description = "examples/ 의 예제를 전부 실행한다"
}

examples.forEach { (name, main) ->
    val task = tasks.register<JavaExec>(name) {
        classpath = sourceSets["main"].runtimeClasspath
        mainClass.set(main)
    }
    runExamples.configure { dependsOn(task) }
}

tasks.named("check") {
    dependsOn(runExamples)
}
