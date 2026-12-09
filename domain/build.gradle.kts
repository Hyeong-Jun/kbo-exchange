// domain: 엔티티, 업무 규칙, 리포지토리, Flyway 마이그레이션. 웹 의존성을 두지 않는다(ArchUnit으로 확인).
plugins {
    `java-library`
}

dependencies {
    // api와 batch가 그대로 쓰도록 api 스코프로 노출한다.
    api("org.springframework.boot:spring-boot-starter-data-jpa")
    api("org.springframework.boot:spring-boot-starter-flyway")
    api("org.springframework.boot:spring-boot-starter-validation")
    implementation("org.flywaydb:flyway-mysql")
    runtimeOnly("org.mariadb.jdbc:mariadb-java-client")

    testImplementation("org.springframework.boot:spring-boot-starter-data-jpa-test")
    testImplementation("org.springframework.boot:spring-boot-starter-flyway-test")
    testImplementation("com.tngtech.archunit:archunit-junit5:1.4.1")
}
