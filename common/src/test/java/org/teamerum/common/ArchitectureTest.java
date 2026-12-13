package org.teamerum.common;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

/** CONVENTIONS 2장: common에는 Spring/Kafka/JDBC가 없다. */
@AnalyzeClasses(packages = "org.teamerum.common")
class ArchitectureTest {

    @ArchTest
    static final ArchRule common_has_no_framework_dependency =
            noClasses()
                    .that()
                    .resideInAPackage("org.teamerum.common..")
                    .should()
                    .dependOnClassesThat()
                    .resideInAnyPackage(
                            "org.springframework..",
                            "org.apache.kafka..",
                            "java.sql..",
                            "javax.sql..");
}
