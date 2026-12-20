package sk.usagesync.core.tools

import sk.usagesync.core.data.Category

/** One category of a ranking: its apps' time added up, and the apps themselves, most time first. */
data class CategoryTotal(
    val category: Category,
    /** The apps' own times added up, as [RankedApp.foregroundMs]. */
    val foregroundMs: Long,
    val launches: Int,
    /** Of all apps' own times, the same base as [RankedApp.share]. */
    val share: Double,
    val apps: List<RankedApp>,
)

/**
 * [TopApps] grouped by category, most time first, Other always last. Uses the apps of the
 * ranking only, so pass the whole ranking ([UsageTools.allApps]), not a top 10.
 */
fun TopApps.byCategory(categoryOf: (pkg: String) -> Category): List<CategoryTotal> =
    apps.groupBy { categoryOf(it.pkg) }
        .map { (category, apps) ->
            CategoryTotal(category, apps.sumOf { it.foregroundMs }, apps.sumOf { it.launches }, apps.sumOf { it.share }, apps)
        }
        .sortedWith(
            compareBy<CategoryTotal> { it.category.isOther }
                .thenByDescending { it.foregroundMs }
                .thenBy { it.category.label },
        )
