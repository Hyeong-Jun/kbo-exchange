// batch: 스케줄러 서버(포트 8081). 경기 결과 수집, 정산, 스냅샷, 푸시 발송이 여기서 돈다.
plugins {
    java
    id("org.springframework.boot")
}

dependencies {
    implementation(project(":domain"))
    implementation(project(":analytics"))
    // 상태 확인(actuator) 엔드포인트를 내기 위해 웹 스타터를 둔다. 사용자 API는 만들지 않는다.
    implementation("org.springframework.boot:spring-boot-starter-webmvc")
    implementation("org.springframework.boot:spring-boot-starter-actuator")

    testImplementation("org.springframework.boot:spring-boot-starter-webmvc-test")
    testImplementation("org.springframework.boot:spring-boot-starter-actuator-test")
}

// 시즌 시뮬레이터(배당 밸런스 확인, docs/api/settlement.md '시즌 시뮬레이터'). 화면 없는 테스트 도구라 테스트 소스에 둔다.
// 실행: .\gradlew.bat :batch:simulateSeason
// 인자: --args="--seasons=2000 --seed=20261212 --dividends=0.5,0.3,0.2,0.1 --out=build/simulation/report.md"
// 보고서는 batch/build/simulation/report.md 와 표준 출력에 쓴다. 시드가 같으면 결과가 같다.
tasks.register<JavaExec>("simulateSeason") {
    group = "verification"
    description = "시즌 시뮬레이터를 돌려 batch/build/simulation/report.md 를 만든다"
    classpath = sourceSets["test"].runtimeClasspath
    mainClass.set("com.kboexchange.batch.simulation.SeasonSimulatorMain")
    workingDir = projectDir
}
