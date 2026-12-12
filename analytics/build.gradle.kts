// analytics: 사용자 행동 분석(docs/api/analytics.md, docs/analytics-design.md).
// 이벤트 사전, 수집·검증, @TrackUsage 와 Aspect, 버퍼, 식별자 연결, 일간 요약, 지표 쿼리, 내 활동, 분석 데이터 삭제.
// domain 에만 의존한다. 컨트롤러는 api, 배치 일정은 batch 모듈에 있다(ArchUnit 으로 확인).
plugins {
    `java-library`
}

dependencies {
    implementation(project(":domain"))
    // @TrackUsage Aspect. api 서버가 이 모듈을 쓰면 AspectJ 자동 프록시가 켜진다.
    implementation("org.springframework.boot:spring-boot-starter-aspectj")
    // 수집 본문(JSON) 검사와 props JSON 저장.
    implementation("org.springframework.boot:spring-boot-starter-jackson")

    testImplementation("org.springframework.boot:spring-boot-starter-data-jpa-test")
    testImplementation("org.springframework.boot:spring-boot-starter-flyway-test")
    testImplementation("org.springframework.boot:spring-boot-starter-aspectj-test")
    testImplementation("com.tngtech.archunit:archunit-junit5:1.4.1")
}
