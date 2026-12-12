// api: 사용자 화면이 부르는 HTTP 서버(포트 8080).
plugins {
    java
    id("org.springframework.boot")
}

dependencies {
    implementation(project(":domain"))
    implementation(project(":analytics"))
    implementation("org.springframework.boot:spring-boot-starter-webmvc")
    implementation("org.springframework.boot:spring-boot-starter-actuator")
    // 인증: 카카오 OAuth2 로그인, 서버 세션(Spring Session JDBC, tb_spring_session). docs/api/auth.md
    implementation("org.springframework.boot:spring-boot-starter-security")
    implementation("org.springframework.boot:spring-boot-starter-security-oauth2-client")
    implementation("org.springframework.boot:spring-boot-starter-session-jdbc")
    annotationProcessor(platform("org.springframework.boot:spring-boot-dependencies:4.1.3"))
    annotationProcessor("org.springframework.boot:spring-boot-configuration-processor")

    testImplementation("org.springframework.boot:spring-boot-starter-webmvc-test")
    testImplementation("org.springframework.boot:spring-boot-starter-actuator-test")
    testImplementation("org.springframework.boot:spring-boot-starter-security-test")
    testImplementation("org.springframework.boot:spring-boot-starter-security-oauth2-client-test")
    testImplementation("org.springframework.boot:spring-boot-starter-session-jdbc-test")
    testImplementation("com.tngtech.archunit:archunit-junit5:1.4.1")
}

// 수집 API 부하 측정용 서버(k6, docs/api/analytics.md '완료 기준'). 테스트 소스에 있어 운영 jar 에 들어가지 않는다.
// 실행: .\gradlew.bat :api:loadTestServer --args="--users=100"  → 다른 창에서 k6 run load/k6/ingest.js
// test 프로필(kbo_exchange_test)로 8080 에 서버를 띄우고, 가짜 내부 계정 세션을 load/k6/sessions.json 에 쓴다.
tasks.register<JavaExec>("loadTestServer") {
    group = "verification"
    description = "k6 부하 측정용 api 서버를 띄우고 테스트 세션을 load/k6/sessions.json 에 쓴다"
    classpath = sourceSets["test"].runtimeClasspath
    mainClass.set("com.kboexchange.api.load.LoadTestServerMain")
    workingDir = projectDir
}
