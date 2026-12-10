// 메인 빌드(JDK 17)에 넣지 않는 독립 빌드다. monta 의 아티팩트가 Java 25 바이트코드라서
// 같은 빌드에 들일 수 없다. 저장소 루트에서 루트 래퍼로 돌린다: ./gradlew -p interop/monta run
rootProject.name = "swapve-interop-monta"

plugins {
    // 로컬에 JDK 25 가 없으면 툴체인을 내려받는다.
    id("org.gradle.toolchains.foojay-resolver-convention") version "1.0.0"
}
