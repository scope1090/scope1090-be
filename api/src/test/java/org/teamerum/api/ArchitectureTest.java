package org.teamerum.api;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

@AnalyzeClasses(packages = "org.teamerum.api", importOptions = ImportOption.DoNotIncludeTests.class)
class ArchitectureTest {

    @ArchTest
    static final ArchRule api_no_writers =
            noClasses().should().dependOnClassesThat().haveSimpleNameEndingWith("Writer");

    @ArchTest
    static final ArchRule inbound_does_not_use_outbound =
            noClasses()
                    .that()
                    .resideInAPackage("..adapter.in..")
                    .should()
                    .dependOnClassesThat()
                    .resideInAPackage("..adapter.out..");

    @ArchTest
    static final ArchRule apps_independent =
            noClasses()
                    .should()
                    .dependOnClassesThat()
                    .resideInAnyPackage(
                            "org.teamerum.collector..",
                            "org.teamerum.processor..",
                            "org.teamerum.sink..");
}
