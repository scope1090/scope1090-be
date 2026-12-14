package org.teamerum.sink;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

@AnalyzeClasses(
        packages = "org.teamerum.sink",
        importOptions = ImportOption.DoNotIncludeTests.class)
class ArchitectureTest {

    @ArchTest
    static final ArchRule writer_ports_are_interfaces =
            classes()
                    .that()
                    .resideInAPackage("..port..")
                    .and()
                    .haveSimpleNameEndingWith("Writer")
                    .should()
                    .beInterfaces();

    @ArchTest
    static final ArchRule inbound_does_not_use_outbound =
            noClasses()
                    .that()
                    .resideInAPackage("..adapter.in..")
                    .should()
                    .dependOnClassesThat()
                    .resideInAPackage("..adapter.out..");

    @ArchTest
    static final ArchRule port_does_not_know_technology =
            noClasses()
                    .that()
                    .resideInAPackage("..port..")
                    .should()
                    .dependOnClassesThat()
                    .resideInAnyPackage(
                            "org.springframework..",
                            "org.apache.kafka..",
                            "io.lettuce..",
                            "java.sql..",
                            "..adapter..");
}
