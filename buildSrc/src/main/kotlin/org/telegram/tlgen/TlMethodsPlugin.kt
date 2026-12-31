/* Modifications Copyright (C) 2026 Ettacent */

package org.telegram.tlgen

import com.android.build.api.variant.AndroidComponentsExtension
import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.InputDirectory
import org.gradle.api.tasks.InputFile
import org.gradle.api.tasks.InputFiles
import org.gradle.api.tasks.Optional
import org.gradle.api.tasks.OutputDirectory
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction
import org.telegram.tlgen.tgnet.TlrpcLayer
import org.telegram.tlgen.gen.MethodsGenerator
import org.telegram.tlgen.lang.TlgenException
import org.telegram.tlgen.lang.TypeMap
import org.telegram.tlgen.schema.TlgenSchema

class TlMethodsPlugin : Plugin<Project> {
    override fun apply(project: Project) {
        val root = project.rootProject.layout.projectDirectory
        val common = root.dir("TMessagesProj/src/main/tlgen")
        val own = project.layout.projectDirectory.dir("src/main/tlgen")
        val isCommon = own.asFile == common.asFile
        val tlrpc = root.file("TMessagesProj/src/main/java/org/telegram/tgnet/TLRPC.java")
        val generate = project.tasks.register("generateTlMethods", GenerateTlMethodsTask::class.java) {
            group = "tlgen"
            description = "Generates the classes listed in methods.tlgen and classes.tlgen"
            layer.set(project.providers.fileContents(tlrpc).asText.map(TlrpcLayer::parse))
            schemeDir.set(root.dir("TMessagesProj/src/main/tlscheme"))
            types.from(common.file("types.tlgen"))
            methods.set(own.file("methods.tlgen"))
            own.file("classes.tlgen").takeIf { it.asFile.isFile }?.let { classes.set(it) }
            if (!isCommon) {
                own.file("types.tlgen").takeIf { it.asFile.isFile }?.let { types.from(it) }
                commonMethods.set(common.file("methods.tlgen"))
                commonClasses.set(common.file("classes.tlgen"))
            }
        }

        val androidComponents = project.extensions.findByType(AndroidComponentsExtension::class.java)
            ?: error("Apply com.android.application/library before org.telegram.tl-methods")
        androidComponents.registerSourceType("tlgen")
        androidComponents.onVariants { variant ->
            variant.sources.java?.addGeneratedSourceDirectory(generate, GenerateTlMethodsTask::outputDir)
        }
    }
}

abstract class GenerateTlMethodsTask : DefaultTask() {
    @get:Input
    abstract val layer: Property<Int>

    @get:InputDirectory
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val schemeDir: DirectoryProperty

    @get:InputFiles
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val types: ConfigurableFileCollection

    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val methods: RegularFileProperty

    @get:Optional
    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val classes: RegularFileProperty

    @get:Optional
    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val commonMethods: RegularFileProperty

    @get:Optional
    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val commonClasses: RegularFileProperty

    @get:OutputDirectory
    abstract val outputDir: DirectoryProperty

    @TaskAction
    fun generate() {
        try {
            val common = commonMethods.orNull?.asFile
            val r = MethodsGenerator(TlgenSchema(schemeDir.get().asFile, layer.get()), TypeMap.parse(types.files))
                .generate(methods.get().asFile, classes.orNull?.asFile, outputDir.get().asFile, common, commonClasses.orNull?.asFile)
            val notListed = if (common == null) ", ${r.notListed} methods of layer ${layer.get()} are not in methods.tlgen" else ""
            val constructors = if (classes.isPresent) ", ${r.constructors} of constructors" else ""
            logger.lifecycle("tlgen: ${r.methods} classes of methods$constructors$notListed")
        } catch (e: TlgenException) {
            throw GradleException("tlgen: " + e.message, e)
        }
    }
}
