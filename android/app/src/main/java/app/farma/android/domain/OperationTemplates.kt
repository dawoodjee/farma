package app.farma.android.domain

data class OperationTemplate(
    val key: String,
    val name: String,
    val icon: String,
    val repeatDays: Int?,
    val hint: String
)

/**
 * Piggery starting points, not prescriptions. Farmers can change the date, scope and next
 * date for every scheduled activity and can add any custom activity. Reminders are prompts;
 * product labels and a veterinarian's advice always come first.
 */
object OperationTemplates {
    val ALL = listOf(
        OperationTemplate(
            key = "deworming",
            name = "Deworming",
            icon = "🪱",
            repeatDays = 90,
            hint = "Follow your vet's deworming plan. Record the product used and the group treated."
        ),
        OperationTemplate(
            key = "biosecurity",
            name = "Biosecurity",
            icon = "🛡️",
            repeatDays = 7,
            hint = "Check boots and visitors, disinfectant, isolation of new stock and clean pens. Review weekly."
        ),
        OperationTemplate(
            key = "sampling",
            name = "Sampling & weigh-ins",
            icon = "⚖️",
            repeatDays = 30,
            hint = "Weigh a sample of pigs, record the average and number weighed, and take a photo."
        ),
        OperationTemplate(
            key = "farrowsure",
            name = "Farrowsure & Litterguard",
            icon = "💉",
            repeatDays = null,
            hint = "For sows, follow the product schedule and your vet. Record the batch and date given."
        ),
        OperationTemplate(
            key = "dip",
            name = "Dip",
            icon = "🛁",
            repeatDays = 30,
            hint = "Ectoparasite control as advised for your herd. Record product, batch and scope."
        ),
        OperationTemplate(
            key = "farrowing",
            name = "Farrowing",
            icon = "🐖",
            repeatDays = null,
            hint = "Prepare the farrowing pen. Record piglets born and any help needed."
        ),
        OperationTemplate(
            key = "weaning",
            name = "Weaning",
            icon = "🍼",
            repeatDays = null,
            hint = "Move weaned pigs to their weaner group and record the count moved."
        ),
        OperationTemplate(
            key = "tooth_clipping",
            name = "Tooth-clipping",
            icon = "🦷",
            repeatDays = null,
            hint = "Follow your farm's piglet care practice and record the group and date."
        ),
        OperationTemplate(
            key = "tail_docking",
            name = "Tail-docking",
            icon = "✂️",
            repeatDays = null,
            hint = "Follow your farm's piglet care practice and record the group and date."
        )
    )

    fun find(key: String): OperationTemplate? = ALL.firstOrNull { it.key == key }
}
