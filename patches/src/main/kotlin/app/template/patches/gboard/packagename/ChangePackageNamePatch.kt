package app.template.patches.gboard.packagename

import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.resourcePatch
import app.morphe.patcher.patch.stringOption
import app.template.patches.shared.Constants.COMPATIBILITY_GBOARD
import org.w3c.dom.Element

private val ORIGINAL_PACKAGE = COMPATIBILITY_GBOARD.packageName

/**
 * Keeping the original name as a prefix keeps Gboard's own prefix checks working
 * (`startsWith("com.google.android.inputmethod.latin")` and SQL `LIKE '...latin%'` filters that
 * recognize Gboard's own editors and exclude them from usage statistics).
 */
private const val DEFAULT_PACKAGE = "com.google.android.inputmethod.latin.morphe"

private val PACKAGE_REGEX = Regex("^[a-zA-Z][a-zA-Z0-9_]*(\\.[a-zA-Z][a-zA-Z0-9_]*)+$")

private const val ANDROID = "android:"

/** Attributes holding class names, resolved relative to the manifest package when they start with '.'. */
private val CLASS_NAME_ATTRIBUTES = mapOf(
    "application" to listOf("name", "backupAgent", "manageSpaceActivity"),
    "activity" to listOf("name", "parentActivityName"),
    "activity-alias" to listOf("name", "targetActivity", "parentActivityName"),
    "service" to listOf("name"),
    "receiver" to listOf("name"),
    "provider" to listOf("name"),
    "instrumentation" to listOf("name"),
)

/** Attributes that reference a permission by name. */
private val PERMISSION_REFERENCE_ATTRIBUTES = listOf("permission", "readPermission", "writePermission")

@Suppress("unused")
val changePackageNamePatch = resourcePatch(
    name = "Change package name",
    description = "Changes the package name so the patched Gboard installs alongside the stock " +
        "(system) Gboard instead of replacing it. Google account features such as sync and " +
        "server-side settings may not work in the renamed copy.",
    default = true,
) {
    compatibleWith(COMPATIBILITY_GBOARD)

    val packageName by stringOption(
        key = "packageName",
        default = DEFAULT_PACKAGE,
        values = mapOf("Default" to DEFAULT_PACKAGE),
        title = "Package name",
        description = "The package name of the patched app. Keep the default prefix " +
            "\"$ORIGINAL_PACKAGE.\" unless you have a reason not to.",
        required = true,
    ) { it != null && it != ORIGINAL_PACKAGE && PACKAGE_REGEX.matches(it) }

    val signingCertificateSha256 by stringOption(
        key = "signingCertificateSha256",
        default = DEFAULT_SIGNING_CERTIFICATE_SHA256,
        title = "Signing certificate SHA-256",
        description = "SHA-256 digest (64 hex characters) of the certificate the patched APK is " +
            "signed with. Gboard checks its own signature at startup; the renamed copy is trusted " +
            "only when signed with this certificate. Leave blank to trust the renamed package " +
            "regardless of certificate (e.g. when signing on-device with an unknown key).",
        required = false,
    ) { isValidSigningCertificateSha256(it) }

    // Options are resolved before any patch executes, so the dependency can read them lazily.
    dependsOn(localSigningCertificatePatch({ packageName!! }, { signingCertificateSha256 }))

    execute {
        val newPackage = packageName!!

        document("AndroidManifest.xml").use { document ->
            val manifest = document.documentElement
            val oldPackage = manifest.getAttribute("package")
            if (oldPackage != ORIGINAL_PACKAGE) {
                throw PatchException("Unexpected package name $oldPackage")
            }

            fun rename(value: String) =
                if (value == oldPackage || value.startsWith("$oldPackage.")) newPackage + value.removePrefix(oldPackage)
                else value

            // Permissions declared by the app must be unique on the device.
            val declaredPermissions = HashSet<String>()

            val elements = document.getElementsByTagName("*")
            for (i in 0 until elements.length) {
                val element = elements.item(i) as Element

                // Component class names stay pointed at the original classes.
                CLASS_NAME_ATTRIBUTES[element.tagName]?.forEach { attribute ->
                    val value = element.getAttribute(ANDROID + attribute)
                    if (value.startsWith(".")) element.setAttribute(ANDROID + attribute, oldPackage + value)
                }

                when (element.tagName) {
                    "permission", "permission-group", "permission-tree" -> {
                        val name = element.getAttribute(ANDROID + "name")
                        if (name.startsWith("$oldPackage.")) {
                            declaredPermissions += name
                            element.setAttribute(ANDROID + "name", rename(name))
                        }
                    }

                    "provider" -> {
                        val authorities = element.getAttribute(ANDROID + "authorities")
                        if (authorities.isNotEmpty()) {
                            element.setAttribute(
                                ANDROID + "authorities",
                                authorities.split(';').joinToString(";") { rename(it) },
                            )
                        }
                    }
                }

                // Task affinities default to the package name; keep explicit ones distinct from stock Gboard.
                val affinity = element.getAttribute(ANDROID + "taskAffinity")
                if (affinity.isNotEmpty() && !affinity.startsWith(newPackage)) {
                    element.setAttribute(ANDROID + "taskAffinity", "$newPackage.$affinity")
                }
            }

            // References to the renamed permissions.
            for (i in 0 until elements.length) {
                val element = elements.item(i) as Element
                val attributes = when (element.tagName) {
                    "uses-permission", "uses-permission-sdk-23" -> listOf("name")
                    else -> PERMISSION_REFERENCE_ATTRIBUTES
                }
                attributes.forEach { attribute ->
                    val value = element.getAttribute(ANDROID + attribute)
                    if (value in declaredPermissions) element.setAttribute(ANDROID + attribute, rename(value))
                }
            }

            // Only honored for system apps, and the renamed copy is not the original package.
            document.getElementsByTagName("original-package").let { list ->
                (0 until list.length).map { list.item(it) }.forEach { it.parentNode.removeChild(it) }
            }

            manifest.setAttribute("package", newPackage)
        }
    }
}
