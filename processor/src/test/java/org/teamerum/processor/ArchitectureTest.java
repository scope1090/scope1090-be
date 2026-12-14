package org.teamerum.processor;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZonedDateTime;

@AnalyzeClasses(
        packages = "org.teamerum.processor",
        importOptions = ImportOption.DoNotIncludeTests.class)
class ArchitectureTest {

    @ArchTest
    static final ArchRule domain_does_not_know_framework =
            noClasses()
                    .that()
                    .resideInAPackage("..processor.domain..")
                    .should()
                    .dependOnClassesThat()
                    .resideInAnyPackage(
                            "org.springframework..",
                            "org.apache.kafka..",
                            "tools.jackson..",
                            "com.fasterxml.jackson..",
                            "io.micrometer..");

    @ArchTest
    static final ArchRule domain_does_not_depend_on_outer_layers =
            noClasses()
                    .that()
                    .resideInAPackage("..processor.domain..")
                    .should()
                    .dependOnClassesThat()
                    .resideInAnyPackage("..processor.topology..", "..processor.config..");

    @ArchTest
    static final ArchRule no_wall_clock =
            noClasses()
                    .that()
                    .resideInAPackage("org.teamerum.processor..")
                    .should()
                    .callMethod(System.class, "currentTimeMillis")
                    .orShould()
                    .callMethod(System.class, "nanoTime")
                    .orShould()
                    .callMethod(Instant.class, "now")
                    .orShould()
                    .callMethod(LocalDateTime.class, "now")
                    .orShould()
                    .callMethod(ZonedDateTime.class, "now")
                    .orShould()
                    .dependOnClassesThat()
                    .haveFullyQualifiedName("java.time.Clock");
}
