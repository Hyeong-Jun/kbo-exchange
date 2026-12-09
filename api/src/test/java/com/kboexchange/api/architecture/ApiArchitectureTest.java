package com.kboexchange.api.architecture;

import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

/** api 모듈의 의존 규칙. 컨트롤러가 아직 없어도 규칙은 미리 둔다(allowEmptyShould). */
@AnalyzeClasses(packages = "com.kboexchange.api", importOptions = ImportOption.DoNotIncludeTests.class)
class ApiArchitectureTest {

    @ArchTest
    static final ArchRule 컨트롤러는_리포지토리를_직접_부르지_않는다 = noClasses()
            .that().resideInAPackage("..controller..")
            .should().dependOnClassesThat().resideInAPackage("..repository..")
            .because("컨트롤러는 서비스를 거친다. 트랜잭션 경계와 분석 기록이 서비스에 있다")
            .allowEmptyShould(true);
}
