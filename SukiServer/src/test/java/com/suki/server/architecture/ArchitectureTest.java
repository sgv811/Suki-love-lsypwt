package com.suki.server.architecture;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Service;
import org.springframework.web.bind.annotation.RestController;

/**
 * 约束 common / framework / module 的依赖方向，防止包结构再次腐化。
 */
@AnalyzeClasses(packages = "com.suki.server", importOptions = ImportOption.DoNotIncludeTests.class)
class ArchitectureTest
{
    @ArchTest
    static final ArchRule commonIsIndependent = noClasses()
            .that().resideInAPackage("..common..")
            .should().dependOnClassesThat().resideInAnyPackage("..framework..", "..config..", "..module..");

    @ArchTest
    static final ArchRule frameworkDoesNotDependOnModules = noClasses()
            .that().resideInAPackage("..framework..")
            .should().dependOnClassesThat().resideInAPackage("..module..");

    @ArchTest
    static final ArchRule identityDoesNotDependOnOtherModules = noClasses()
            .that().resideInAPackage("..module.identity..")
            .should().dependOnClassesThat().resideInAnyPackage(
                    "..module.sukilog..", "..module.album..", "..module.health..");

    @ArchTest
    static final ArchRule sukilogRespectsBoundaries = noClasses()
            .that().resideInAPackage("..module.sukilog..")
            .should().dependOnClassesThat().resideInAnyPackage(
                    "..module.identity.mapper..", "..module.identity.entity..",
                    "..module.identity.service..", "..module.identity.dto..",
                    "..module.album..", "..module.health..");

    @ArchTest
    static final ArchRule albumRespectsBoundaries = noClasses()
            .that().resideInAPackage("..module.album..")
            .should().dependOnClassesThat().resideInAnyPackage(
                    "..module.identity.mapper..", "..module.identity.entity..",
                    "..module.identity.service..", "..module.identity.dto..",
                    "..module.sukilog..", "..module.health..");

    @ArchTest
    static final ArchRule moduleSlicesAreFreeOfCycles = com.tngtech.archunit.library.dependencies.SlicesRuleDefinition
            .slices().matching("com.suki.server.module.(*)..").should().beFreeOfCycles();

    @ArchTest
    static final ArchRule controllersDoNotUseMappers = noClasses()
            .that().resideInAPackage("..controller..")
            .should().dependOnClassesThat().resideInAPackage("..mapper..");

    @ArchTest
    static final ArchRule ossIsEncapsulated = noClasses()
            .that().resideOutsideOfPackage("..framework.storage..")
            .should().dependOnClassesThat().resideInAPackage("com.aliyun.oss..");

    @ArchTest
    static final ArchRule servicesDoNotTouchServlet = noClasses()
            .that().resideInAPackage("..service..")
            .should().dependOnClassesThat().resideInAnyPackage(
                    "jakarta.servlet.http.HttpServletRequest", "jakarta.servlet.http.HttpServletResponse");

    @ArchTest
    static final ArchRule restControllersLiveInModuleControllers = classes()
            .that().areAnnotatedWith(RestController.class)
            .should().resideInAPackage("..module..controller..");

    @ArchTest
    static final ArchRule propertiesLiveInConfigProperties = classes()
            .that().areAnnotatedWith(ConfigurationProperties.class)
            .should().resideInAPackage("..config.properties..");

    @ArchTest
    static final ArchRule servicesLiveInServiceImpl = classes()
            .that().areAnnotatedWith(Service.class)
            .should().resideInAPackage("..service.impl..");
}