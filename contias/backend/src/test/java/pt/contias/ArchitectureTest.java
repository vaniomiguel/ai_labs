package pt.contias;

import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import org.junit.jupiter.api.Test;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
import static com.tngtech.archunit.library.dependencies.SlicesRuleDefinition.slices;

class ArchitectureTest {
    private static final JavaClasses APPLICATION = new ClassFileImporter()
            .withImportOption(new ImportOption.DoNotIncludeTests())
            .importPackages("pt.contias");

    @Test
    void applicationLayersHaveNoCycles() {
        slices().matching("pt.contias.(*)..").should().beFreeOfCycles().check(APPLICATION);
    }

    @Test
    void controllersDelegatePersistence() {
        noClasses().that().resideInAPackage("pt.contias.controller..")
                .should().dependOnClassesThat().resideInAnyPackage(
                        "pt.contias.repository..", "java.sql..", "javax.sql..", "org.springframework.jdbc..",
                        "org.springframework.data.jpa..", "jakarta.persistence..")
                .check(APPLICATION);
    }

    @Test
    void businessAndPersistenceLayersStayIndependentOfHttp() {
        noClasses().that().resideInAnyPackage("pt.contias.service..", "pt.contias.repository..",
                        "pt.contias.domain..", "pt.contias.entity..")
                .should().dependOnClassesThat().resideInAnyPackage(
                        "pt.contias.controller..", "jakarta.servlet..", "org.springframework.web..",
                        "org.springframework.http..")
                .check(APPLICATION);
    }

    @Test
    void entitiesAndDomainValuesStayIndependentOfDtoAndServices() {
        noClasses().that().resideInAnyPackage("pt.contias.entity..", "pt.contias.domain..")
                .should().dependOnClassesThat().resideInAnyPackage(
                        "pt.contias.dto..", "pt.contias.repository..", "pt.contias.service..")
                .check(APPLICATION);
    }
}
