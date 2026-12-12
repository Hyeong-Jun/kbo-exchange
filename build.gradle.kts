// 모든 모듈의 공통 설정. 모듈별 의존성은 각 모듈의 build.gradle.kts에 둔다.
plugins {
    id("org.springframework.boot") version "4.1.3" apply false
}

val springBootVersion = "4.1.3"

allprojects {
    group = "com.kboexchange"
    version = "0.0.1-SNAPSHOT"

    repositories {
        mavenCentral()
    }
}

subprojects {
    plugins.withType<JavaPlugin> {
        extensions.configure<JavaPluginExtension> {
            toolchain {
                languageVersion = JavaLanguageVersion.of(25)
            }
        }

        dependencies {
            // 라이브러리 버전은 Spring Boot BOM 하나로 맞춘다.
            add("implementation", platform("org.springframework.boot:spring-boot-dependencies:$springBootVersion"))
            add("testRuntimeOnly", "org.junit.platform:junit-platform-launcher")
        }

        tasks.withType<JavaCompile>().configureEach {
            options.encoding = "UTF-8"
            // @TrackUsage 속성 식(#인자이름)이 인자 이름을 읽는다. Boot 플러그인이 없는 모듈(analytics 테스트)도 같게 둔다.
            options.compilerArgs.add("-parameters")
        }

        tasks.withType<Javadoc>().configureEach {
            options.encoding = "UTF-8"
        }

        tasks.withType<Test>().configureEach {
            useJUnitPlatform()
            systemProperty("file.encoding", "UTF-8")
            // 시각은 UTC로 저장한다는 규칙을 테스트 JVM에서도 그대로 둔다.
            systemProperty("user.timezone", "UTC")
            testLogging {
                events("passed", "skipped", "failed")
                exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
            }
        }
    }
}
