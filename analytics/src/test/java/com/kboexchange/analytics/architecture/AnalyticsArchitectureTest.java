package com.kboexchange.analytics.architecture;

import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

/**
 * analytics 모듈 규칙(docs/api/analytics.md '모듈과 의존'): domain 에만 의존하고 웹·서블릿을 모른다.
 * 컨트롤러는 api, 배치 일정은 batch 에 둔다. 나중에 별도 서비스로 뗄 때 경계가 그대로 남게 하기 위해서다.
 */
class AnalyticsArchitectureTest {

    private static JavaClasses classes;

    @BeforeAll
    static void importClasses() {
        classes = new ClassFileImporter()
                .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
                .importPackages("com.kboexchange.analytics");
    }

    @Test
    @DisplayName("analytics 는 api·batch 모듈을 모른다")
    void doesNotDependOnServers() {
        noClasses().that().resideInAPackage("com.kboexchange.analytics..")
                .should().dependOnClassesThat().resideInAnyPackage("com.kboexchange.api..", "com.kboexchange.batch..")
                .check(classes);
    }

    @Test
    @DisplayName("analytics 는 웹·서블릿·스케줄을 쓰지 않는다(HTTP 는 api, 일정은 batch)")
    void noWebOrScheduling() {
        noClasses().that().resideInAPackage("com.kboexchange.analytics..")
                .should().dependOnClassesThat().resideInAnyPackage(
                        "org.springframework.web..", "jakarta.servlet..", "org.springframework.security..")
                .orShould().dependOnClassesThat().haveFullyQualifiedName("org.springframework.scheduling.annotation.Scheduled")
                .check(classes);
    }

    @Test
    @DisplayName("analytics 는 JPA 엔티티를 만들지 않고 JdbcClient 로 쓴다(업무 엔티티와 분리)")
    void noEntities() {
        noClasses().that().resideInAPackage("com.kboexchange.analytics..")
                .should().beAnnotatedWith("jakarta.persistence.Entity")
                .check(classes);
    }
}
