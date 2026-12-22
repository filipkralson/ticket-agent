package ticketagent;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
import static com.tngtech.archunit.library.Architectures.onionArchitecture;

import com.tngtech.archunit.base.DescribedPredicate;
import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;
import ticketagent.infrastructure.Json;

/** Dependencies may only point inwards: adapters → application → domain. */
@AnalyzeClasses(packages = "ticketagent", importOptions = ImportOption.DoNotIncludeTests.class)
class ArchitectureTest {

    @ArchTest
    static final ArchRule layers = onionArchitecture()
            .domainModels("..domain..")
            .domainServices("..domain..")
            .applicationServices("..application..")
            .adapter("web", "..web..")
            .adapter("ai", "..infrastructure.ai..")
            .adapter("graph", "..infrastructure.graph..")
            .adapter("langfuse", "..infrastructure.langfuse..")
            .adapter("shop", "..infrastructure.shop..")
            .adapter("storage", "..infrastructure.storage..")
            // The composition root knows all layers, but none depends on it.
            .ignoreDependency(
                    DescribedPredicate.describe(
                            "composition root", c -> c.getPackageName().equals("ticketagent")),
                    DescribedPredicate.alwaysTrue())
            // The shared JSON format is not an adapter, all of them use it.
            .ignoreDependency(
                    DescribedPredicate.describe(
                            "Json", c -> c.isEquivalentTo(Json.class)),
                    DescribedPredicate.alwaysTrue());

    @ArchTest
    static final ArchRule domainIsPlainJava =
            classes().that().resideInAPackage("..domain..")
                    .should().onlyDependOnClassesThat().resideInAnyPackage("..domain..", "java..");

    @ArchTest
    static final ArchRule applicationKnowsNoFramework =
            classes().that().resideInAPackage("..application..")
                    .should().onlyDependOnClassesThat()
                    .resideInAnyPackage("..application..", "..domain..", "java..", "org.slf4j..");
}
