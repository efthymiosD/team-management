package com.decoupledx.teammanagement.architecture

import com.decoupledx.common.event.DomainEvent
import com.tngtech.archunit.base.DescribedPredicate
import com.tngtech.archunit.core.domain.JavaClass
import com.tngtech.archunit.core.domain.JavaClasses
import com.tngtech.archunit.core.importer.ClassFileImporter
import spock.lang.Specification

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses

/**
 * ADR-0001 rules 4/7/9/10 + the hexagonal dependency direction and ADR-0003,
 * enforced project-wide (ported from the Reservation System's
 * ModuleStructureTest + RecordPlacementTest).
 */
class ModuleStructureSpec extends Specification {

    private static final JavaClasses CLASSES =
            new ClassFileImporter().importPackages("com.decoupledx.teammanagement")

    // rule 4: inbound ports are public interfaces in <module>.domain.port
    private static final DescribedPredicate<JavaClass> PORT_CLASSES = DescribedPredicate
            .describe("inbound port classes of any module (the ports' ?DataValue "
                    + "language records excluded — they carry their own rule)", candidate ->
                    candidate.getPackageName().contains(".domain.port")
                            && !(candidate.getSimpleName().endsWith("DataValue")
                            || candidate.getSimpleName().endsWith("DataValueBuilder")))

    // rule 4 (amendment 2026-11-08): the ports' …DataValue language records in
    // <module>.domain.port
    private static final DescribedPredicate<JavaClass> PORT_LANGUAGE_CLASSES = DescribedPredicate
            .describe("port-language …DataValue records of any module", candidate ->
                    candidate.getPackageName().contains(".domain.port")
                            && candidate.getSimpleName().endsWith("DataValue"))

    // rules 7 + 9: controllers drive their own domain ports
    private static final DescribedPredicate<JavaClass> CONTROLLERS = DescribedPredicate
            .describe("web controllers of any module", candidate ->
                    candidate.getPackageName().contains(".adapter")
                            && !candidate.getPackageName().contains(".adapter.api")
                            && candidate.getSimpleName().endsWith("Controller"))

    private static final DescribedPredicate<JavaClass> HAND_WRITTEN_NESTED =
            new DescribedPredicate<JavaClass>("hand-written nested types") {
                @Override
                boolean test(JavaClass input) {
                    def name = input.getName()
                    if (!name.contains('$')) {
                        return false
                    }
                    // Compiler-generated artifacts are exempt: Lombok builders,
                    // anonymous Outer$1..$n, and Groovy's closure classes.
                    def segments = name.split('\\$')
                    boolean groovyClosure = segments.any { it.toLowerCase().contains('closure') }
                    return !groovyClosure
                            && !(name ==~ /.*\$\w*Builder$/)
                            && !(name ==~ /.*\$\d+$/)
                }
            }

    // hexagonal direction: the ports' …DataValue language lives in domain.port
    // (2026-11-08 ADR-0001 amendment) — the domain subtree imports NOTHING from
    // persistence/web/scheduling adapters. Consuming OTHER modules' adapter.api
    // types is the single sanctioned cross-module edge (ADR-0002: feature
    // domains call other modules' APIs).
    private static final DescribedPredicate<JavaClass> DOMAIN_SUBTREE = DescribedPredicate
            .describe("classes inside a module's domain subtree", candidate ->
                    candidate.getPackageName().endsWith(".domain")
                            || candidate.getPackageName().contains(".domain."))

    def "inbound ports are public interfaces"() {
        expect:
        classes()
                .that(PORT_CLASSES)
                .should().bePublic()
                .andShould().beInterfaces()
                .because("ADR-0001 rule 4: inbound ports are public interfaces "
                        + "accessible from the module's adapter package")
                .check(CLASSES)
    }


    def "the port-language …DataValue records are public in domain.port"() {
        expect:
        classes()
                .that(PORT_LANGUAGE_CLASSES)
                .should().bePublic()
                .andShould().beRecords()
                .because("ADR-0001 rule 4 amendment (2026-11-08): the "
                        + "repository-port language records live in domain.port as "
                        + "public immutable records — the data shape the ports speak")
                .check(CLASSES)
    }

    def "web controllers never depend on the persistence adapter (ADR-0001 rule 7)"() {
        expect:
        noClasses()
                .that(CONTROLLERS)
                .should().dependOnClassesThat()
                .resideInAnyPackage("..adapter.persistence..")
                .because("ADR-0001: controllers drive inbound ports; the"
                        + " persistence adapter is a sibling they may never touch."
                        + " (Controller-local request records in the same"
                        + " .adapter.web package are deliberately NOT flagged.)")
                .check(CLASSES)
    }

    def "domain never depends on persistence/web/scheduling adapters (hexagonal direction)"() {
        expect:
        noClasses()
                .that(DOMAIN_SUBTREE)
                .should().dependOnClassesThat()
                .resideInAnyPackage("..adapter.persistence..", "..adapter.web..",
                        "..adapter.scheduling..")
                .because("hexagonal dependency direction: adapters depend on the "
                        + "domain, never the domain on adapters — the ports' "
                        + "…DataValue language records live in domain.port since the "
                        + "2026-11-08 ADR-0001 amendment. Consuming other modules' "
                        + "adapter.api types is the one sanctioned cross-module edge "
                        + "(ADR-0002) and is deliberately allowed.")
                .check(CLASSES)
    }

    def "Playerprofile API delegates reads and claim work to domain services"() {
        expect:
        noClasses().that().resideInAPackage("..playerprofile.adapter.api")
                .and().haveSimpleNameStartingWith("PlayerProfileApi")
                .should().dependOnClassesThat()
                .resideInAnyPackage("..identity..", "..adapter.persistence..", "org.springframework.dao..",
                        "com.decoupledx.common.tokens..", "com.decoupledx.common.error..")
                .check(CLASSES)
        noClasses().that().resideInAPackage("..playerprofile.adapter.api")
                .and().haveSimpleNameStartingWith("PlayerProfileApi")
                .should().dependOnClassesThat().haveSimpleNameEndingWith("Repository")
                .check(CLASSES)
    }

    def "rating sources and identity projections do not depend on the replay coordinator or its consumers"() {
        expect:
        noClasses().that().resideInAPackage("..playerprofile..")
                .should().dependOnClassesThat()
                .resideInAnyPackage("..match..", "..ranking..", "..team..", "..matchsides..")
                .check(CLASSES)
        noClasses().that().resideInAPackage("..match..")
                .should().dependOnClassesThat().resideInAnyPackage("..ranking..", "..matchsides..")
                .check(CLASSES)
        // FEAT-004 (D2): the match history resolves per-side CURRENT power
        // through the playerprofile batched display read. The edge is
        // one-directional — the first rule keeps playerprofile free of any
        // match dependency, so the new match → playerprofile edge stays
        // acyclic (Modulith's verify() re-checks it at the module level).
    }

    def "every type is a top-level type (records in their own files)"() {
        expect:
        noClasses()
                .that(HAND_WRITTEN_NESTED)
                .should().beNestedClasses()
                .because("nested records hurt discoverability (ADR-0003): "
                        + "every record gets its own top-level file")
                .allowEmptyShould(true)
                .check(CLASSES)
    }

    def "feature event payloads are public records in module APIs, outside the shared kernel"() {
        expect:
        classes()
                .that().implement(DomainEvent)
                .should().beRecords()
                .andShould().bePublic()
                .andShould().resideInAPackage("com.decoupledx.teammanagement.*.adapter.api")
                .andShould().resideOutsideOfPackage("com.decoupledx.teammanagement.shared..")
                .check(CLASSES)
    }
}
