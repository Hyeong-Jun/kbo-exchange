package com.kboexchange.domain.architecture;

import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

/**
 * domain 모듈의 의존 규칙. 어기면 빌드가 실패한다.
 *
 * <p>패키지 모양: com.kboexchange.domain.{도메인}.{domain | repository | service | dto}
 */
@AnalyzeClasses(packages = "com.kboexchange.domain", importOptions = ImportOption.DoNotIncludeTests.class)
class DomainArchitectureTest {

    @ArchTest
    static final ArchRule domain_모듈은_웹에_의존하지_않는다 = noClasses()
            .should().dependOnClassesThat()
            .resideInAnyPackage("org.springframework.web..", "jakarta.servlet..")
            .because("domain 모듈은 api와 batch 양쪽에서 쓰는 순수 업무 규칙이다");

    @ArchTest
    static final ArchRule domain_모듈은_analytics를_모른다 = noClasses()
            .should().dependOnClassesThat()
            .resideInAPackage("com.kboexchange.analytics..")
            .because("분석에 알릴 일은 스프링 이벤트로만 낸다(docs/api/analytics.md '모듈과 의존')");

    @ArchTest
    static final ArchRule 엔티티와_규칙은_서비스_리포지토리_DTO에_의존하지_않는다 = noClasses()
            .that().resideInAPackage("com.kboexchange.domain.*.domain..")
            .should().dependOnClassesThat()
            .resideInAnyPackage("..service..", "..repository..", "..dto..")
            .because("업무 규칙은 저장 방식이나 전달 형식을 모르게 둔다");

    @ArchTest
    static final ArchRule 리포지토리는_서비스에_의존하지_않는다 = noClasses()
            .that().resideInAPackage("..repository..")
            .should().dependOnClassesThat().resideInAPackage("..service..")
            .because("의존 방향은 service → repository → domain 한쪽이다");
}
