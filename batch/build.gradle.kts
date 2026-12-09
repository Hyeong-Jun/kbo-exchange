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
