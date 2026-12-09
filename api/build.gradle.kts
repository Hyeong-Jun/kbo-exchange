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
    annotationProcessor(platform("org.springframework.boot:spring-boot-dependencies:4.1.3"))
    annotationProcessor("org.springframework.boot:spring-boot-configuration-processor")

    testImplementation("org.springframework.boot:spring-boot-starter-webmvc-test")
    testImplementation("org.springframework.boot:spring-boot-starter-actuator-test")
    testImplementation("com.tngtech.archunit:archunit-junit5:1.4.1")
}
