package com.mapmory.backend.support;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

import com.tngtech.archunit.base.DescribedPredicate;
import com.tngtech.archunit.core.domain.AccessTarget.ConstructorCallTarget;
import com.tngtech.archunit.core.domain.AccessTarget.ConstructorReferenceTarget;
import com.tngtech.archunit.core.domain.JavaAccess;
import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;
import org.testcontainers.containers.GenericContainer;

/**
 * 테스트가 MySQL 컨테이너를 따로 띄우지 않게 막는다.
 *
 * 컨테이너 하나를 띄우는 데 약 10초가 걸린다. 2026-08에 컨테이너를 테스트 JVM 하나에서 같이 쓰도록 바꿨지만,
 * 그 뒤 마이그레이션 테스트가 하나씩 추가되며 테스트마다 컨테이너를 새로 띄워 CI가 다시 4분대가 됐다(#594).
 * 규칙이 주석에만 있어서 어겨도 아무것도 실패하지 않았기 때문이다.
 *
 * 컨테이너는 {@link MySqlTestContainerSupport}만 만든다.
 *   - DB가 필요한 통합 테스트는 IntegrationTest를 상속한다.
 *   - 빈 DB나 옛 버전 스키마가 필요한 테스트는 {@link MigrationTestDatabase#create()}로 공용 컨테이너 안에 새 DB를 받는다.
 *
 * 컴파일된 테스트 클래스의 생성자 호출과 생성자 참조(MySQLContainer::new)를 본다. GenericContainer와 그 하위 타입
 * (MySQLContainer, 테스트에서 만든 하위 클래스, 익명 하위 클래스)의 생성자를 부르면 실패하고, 주석이나 문자열에 적힌 코드는 보지 않는다.
 * 라이브러리 안에서 생성자를 부르는 경로(MySQLContainerProvider, jdbc:tc: URL)는 잡지 않는다.
 */
@AnalyzeClasses(packages = "com.mapmory", importOptions = ImportOption.OnlyIncludeTests.class)
class SharedMySqlContainerGuardTest {

    private static final DescribedPredicate<JavaAccess<?>> CONTAINER_CONSTRUCTOR = DescribedPredicate.describe(
            "GenericContainer 또는 그 하위 타입의 생성자",
            access -> (access.getTarget() instanceof ConstructorCallTarget
                    || access.getTarget() instanceof ConstructorReferenceTarget)
                    && access.getTargetOwner().isAssignableTo(GenericContainer.class));

    @ArchTest
    static final ArchRule MySqlTestContainerSupport_밖에서는_컨테이너를_만들지_않는다 = noClasses()
            .that().doNotBelongToAnyOf(MySqlTestContainerSupport.class)
            .should().accessTargetWhere(CONTAINER_CONSTRUCTOR)
            .because("MySQL 컨테이너를 따로 띄우면 하나에 약 10초씩 CI가 느려진다. "
                    + "통합 테스트는 IntegrationTest를 상속하고, 빈 DB가 필요하면 MigrationTestDatabase.create()를 쓴다");
}
