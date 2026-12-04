package media.sovereign.sovemu.core

// The touch controller's layout for each system: only the buttons the console's pad has, labelled
// as the console prints them (the server's `System.controls`), placed as on that pad. Which
// buttons a system has and what each is called is the server's (docs/CONTROLLERS.md); where each
// sits on a touch screen is this client's alone.

/** One on-screen button: the RetroPad button it presses and the console's label for it. */
data class TouchKey(val button: Button, val label: String)

/**
 * A face button placed on the right-hand cluster: [col] and [row] in button steps from its top
 * left (fractions stagger a row, as on a handheld's diagonal pair).
 */
data class TouchFaceKey(val key: TouchKey, val col: Float, val row: Float)

/**
 * A system's touch controls. The D-pad and [face] buttons sit along the bottom, [meta] (Select,
 * Start and any button with no place of its own) between them, and the shoulder buttons at the
 * top corners, [left] and [right] each listed top to bottom.
 */
data class TouchLayout(
    val face: List<TouchFaceKey>,
    val left: List<TouchKey>,
    val right: List<TouchKey>,
    val meta: List<TouchKey>,
) {
    /** The face cluster's size in button steps, for laying it out. */
    val faceCols: Float get() = (face.maxOfOrNull { it.col } ?: -1f) + 1f
    val faceRows: Float get() = (face.maxOfOrNull { it.row } ?: -1f) + 1f
}

object TouchLayouts {
    private class Template(
        val face: List<Triple<Button, Float, Float>>,
        val left: List<Button> = emptyList(),
        val right: List<Button> = emptyList(),
    )

    private val D_PAD = setOf(Button.UP, Button.DOWN, Button.LEFT, Button.RIGHT)

    // The pads' own arrangements. Each names RetroPad buttons; the system's labels go on them.
    private val ROW = Template(listOf(Triple(Button.B, 0f, 0f), Triple(Button.A, 1f, 0f)))
    private val DIAGONAL =
        Template(listOf(Triple(Button.B, 0f, 0.5f), Triple(Button.A, 1f, 0f)))
    private val DIAMOND = listOf(
        Triple(Button.X, 1f, 0f),
        Triple(Button.Y, 0f, 1f),
        Triple(Button.A, 2f, 1f),
        Triple(Button.B, 1f, 2f),
    )

    private val TEMPLATES: Map<String, Template> = buildMap {
        for (s in listOf("nes", "pcengine", "pcenginecd", "mastersystem", "sg1000", "atari7800")) {
            put(s, ROW)
        }
        for (s in listOf("gb", "gbc", "gamegear", "ngp", "ngpc", "wswan", "wswanc", "lynx")) {
            put(s, DIAGONAL)
        }
        put("gba", Template(DIAGONAL.face, left = listOf(Button.L), right = listOf(Button.R)))
        put(
            "virtualboy",
            Template(DIAGONAL.face, left = listOf(Button.L), right = listOf(Button.R)),
        )
        put("snes", Template(DIAMOND, left = listOf(Button.L), right = listOf(Button.R)))
        for (s in listOf("psx", "ps2")) {
            put(
                s,
                Template(
                    DIAMOND,
                    left = listOf(Button.L2, Button.L),
                    right = listOf(Button.R2, Button.R),
                ),
            )
        }
        put(
            "dreamcast",
            Template(DIAMOND, left = listOf(Button.L2), right = listOf(Button.R2)),
        )
        put(
            "gamecube",
            Template(
                DIAMOND,
                left = listOf(Button.L2),
                right = listOf(Button.R2, Button.R),
            ),
        )
        // Six buttons in two rows: X Y Z over A B C.
        val sixRows = Template(
            listOf(
                Triple(Button.L, 0f, 0f),
                Triple(Button.X, 1f, 0f),
                Triple(Button.R, 2f, 0f),
                Triple(Button.Y, 0f, 1f),
                Triple(Button.B, 1f, 1f),
                Triple(Button.A, 2f, 1f),
            ),
        )
        for (s in listOf("megadrive", "segacd", "sega32x")) put(s, sixRows)
        put(
            "fbneo",
            Template(
                listOf(
                    Triple(Button.Y, 0f, 0f),
                    Triple(Button.X, 1f, 0f),
                    Triple(Button.L, 2f, 0f),
                    Triple(Button.B, 0f, 1f),
                    Triple(Button.A, 1f, 1f),
                    Triple(Button.R, 2f, 1f),
                ),
            ),
        )
        // Four in an arc, rising to the right.
        put(
            "neogeo",
            Template(
                listOf(
                    Triple(Button.B, 0f, 1f),
                    Triple(Button.A, 1f, 0.5f),
                    Triple(Button.Y, 2f, 0.15f),
                    Triple(Button.X, 3f, 0f),
                ),
            ),
        )
        put(
            "vectrex",
            Template(
                listOf(
                    Triple(Button.A, 0f, 0f),
                    Triple(Button.B, 1f, 0f),
                    Triple(Button.X, 2f, 0f),
                    Triple(Button.Y, 3f, 0f),
                ),
            ),
        )
        put("atari2600", Template(listOf(Triple(Button.B, 0f, 0f))))
        // A over B, as the pad has them; Z is the trigger under the left hand.
        put(
            "n64",
            Template(
                listOf(Triple(Button.Y, 0f, 0f), Triple(Button.B, 1f, 1f)),
                left = listOf(Button.L, Button.L2),
                right = listOf(Button.R),
            ),
        )
        put("intellivision", Template(ROW.face))
        put("colecovision", Template(ROW.face))
    }

    /** A system with no template of its own: a modern pad's. */
    private val GENERIC = Template(
        DIAMOND,
        left = listOf(Button.L2, Button.L),
        right = listOf(Button.R2, Button.R),
    )

    /** The order the centre row starts with; anything else follows in the system's order. */
    private val META_FIRST = listOf(Button.SELECT, Button.START)

    /**
     * [system]'s touch layout. [buttons] are the system's own (the server's labels, in its order);
     * null until they have loaded, when the template's buttons show their RetroPad names. A
     * button the system has that its template does not place goes in the centre row.
     */
    fun of(system: String, buttons: List<SystemButton>?): TouchLayout {
        val template = TEMPLATES[system] ?: GENERIC
        val labels: Map<Button, String> = buttons?.associate { it.button to it.label }
            ?: (template.face.map { it.first } + template.left + template.right + META_FIRST)
                .associateWith { it.name.lowercase().replaceFirstChar(Char::uppercase) }
        fun key(b: Button) = labels[b]?.let { TouchKey(b, it) }
        val face = template.face.mapNotNull { (b, col, row) ->
            key(b)?.let { TouchFaceKey(it, col, row) }
        }
        val left = template.left.mapNotNull(::key)
        val right = template.right.mapNotNull(::key)
        val placed = face.map { it.key.button }.toSet() + left.map { it.button } +
            right.map { it.button } + D_PAD
        val rest = labels.keys.filter { it !in placed }
        val meta = (META_FIRST.filter { it in rest } + rest.filter { it !in META_FIRST })
            .mapNotNull(::key)
        return TouchLayout(face, left, right, meta)
    }
}
