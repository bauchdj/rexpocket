package me.leaver.rexpocket.core

// The key bar's keys, where each sits and in what order, as the person arranged them in Settings ›
// Keyboard › Arrange keys, and the key groups - Fn and the panels like it.

/** The bar's three groups: the small one at the left, the wide pill that scrolls, and the one at the right. */
enum class Pill { Left, Keys, Rest }

/** The headings the catalogue of keys is offered under, in the order they are shown. */
enum class KeyKind { Bar, Group, Left, Rest, Desk, Arrow, Control, Symbol, LetterOrDigit }

/**
 * A key the bar can draw, on any pill or in a group's panel. Each has a stored name ([pref]) and
 * lives in one [pill]: the left and right pills hold only their own keys, the thumb's fixed places,
 * and every other key may sit in the key pill. Every key but the group keys and the small pills' may
 * also sit in a group's panel ([inGroups]). The keyboard key cannot be removed: it is the one way to
 * bring the phone keyboard back once it is down.
 */
sealed class BarKey(val pref: String, val kind: KeyKind) {
    val pill: Pill
        get() = when (kind) {
            KeyKind.Left -> Pill.Left
            KeyKind.Rest -> Pill.Rest
            else -> Pill.Keys
        }
    val removable: Boolean get() = this != Keyboard
    val inGroups: Boolean get() = kind != KeyKind.Group && kind != KeyKind.Left && kind != KeyKind.Rest

    /** True when the key's face is one narrow character, so a panel row takes seven of them. */
    val narrow: Boolean get() = this is Typed || this is Arrow || this == Slash

    data object Escape : BarKey("escape", KeyKind.Bar)
    data object CtrlC : BarKey("ctrl_c", KeyKind.Bar)
    data object Tab : BarKey("tab", KeyKind.Bar)
    data object Enter : BarKey("enter", KeyKind.Bar)
    data object Ctrl : BarKey("ctrl", KeyKind.Bar)
    data object Shift : BarKey("shift", KeyKind.Bar)
    data object Alt : BarKey("alt", KeyKind.Bar)
    data object Paste : BarKey("paste", KeyKind.Bar)
    data object Attach : BarKey("attach", KeyKind.Bar)
    data object Slash : BarKey("slash", KeyKind.Bar)

    /** Opens the command palette. */
    data object CommandPalette : BarKey("command_palette", KeyKind.Left)

    /** Shows or puts away the compose bar above the key bar. */
    data object ComposeInput : BarKey("compose_input", KeyKind.Left)
    data object Arrows : BarKey("arrows", KeyKind.Rest)
    data object Keyboard : BarKey("keyboard", KeyKind.Rest)

    /** Whether the terminal is resized for the keyboard: a switch, lit while it is on. */
    data object ResizeOnKeyboard : BarKey("resize_on_keyboard", KeyKind.Rest)

    /** Opens Insert path: a folder browser of the host that types the path picked into the pane. */
    data object InsertPath : BarKey("insert_path", KeyKind.Bar)

    /** Turns full screen on or off for the terminal. */
    data object FullScreen : BarKey("full_screen", KeyKind.Rest)

    /**
     * A stored name this build does not know: a key of a later or an earlier build (the prompt
     * composer's `compose`, the `quick_replies` panel). It is never drawn, never listed and never
     * offered, but it stays in its place in the stored list and is written back as it was.
     */
    data class Unknown(val name: String) : BarKey(name, KeyKind.Bar)

    /** The key that pins group [id]'s panel. Fn's keeps the name it had before groups. */
    data class Group(val id: String) : BarKey(if (id == FN_GROUP) "fn" else "group_$id", KeyKind.Group)

    /** Home, End, the page keys, Ins, Del, F1 to F12: sent as a desk keyboard sends them. */
    data class Desk(val key: DeskKey) : BarKey(deskPref(key), KeyKind.Desk)

    /** One arrow, [code] as Rex names it (`arrow_up`); held, it repeats as the arrow pad's do. */
    data class Arrow(val code: String) : BarKey(code, KeyKind.Arrow)

    /** C-[letter] in one tap: the chords behind a held `ctrl`. C-c is [CtrlC], with its own setting. */
    data class Chord(val letter: Char) : BarKey("ctrl_$letter", KeyKind.Control)

    /** A key that types [char]: space, a letter, a digit or a symbol. */
    data class Typed(val char: Char) : BarKey(
        "char_" + char.code.toString(16),
        if (char.isLetterOrDigit()) KeyKind.LetterOrDigit else KeyKind.Symbol,
    )

    override fun toString(): String = pref

    companion object {
        /** Fn's group id: the panel the bar has always had. */
        const val FN_GROUP = "fn"

        // Lazy, as a sealed class's companion is set up while its first object is: a list made
        // eagerly here could hold an object not yet made.
        val Fn: Group by lazy { Group(FN_GROUP) }

        val ARROW_CODES = listOf("arrow_up", "arrow_down", "arrow_left", "arrow_right")

        /** The keys a [Typed] may type: space, then the printable ASCII but capitals (Shift makes those) and `/`, the bar's own. */
        val TYPED_CHARS: List<Char> = listOf(' ') + ('!'..'~').filter { it != '/' && it !in 'A'..'Z' }

        /**
         * Every key there is but the group keys, under its heading: what the Add keys page offers.
         * Group keys are the arrangement's own (see [KeyArrangement.catalogue]).
         */
        val catalogue: List<BarKey> by lazy {
            listOf(Escape, CtrlC, Tab, Enter, Ctrl, Shift, Alt, Paste, Attach, InsertPath, Slash, CommandPalette, ComposeInput, Arrows, Keyboard, ResizeOnKeyboard, FullScreen) +
                DeskKey.entries.map { Desk(it) } +
                ARROW_CODES.map { Arrow(it) } +
                ('a'..'z').filter { it != 'c' }.map { Chord(it) } +
                TYPED_CHARS.filter { !it.isLetterOrDigit() }.map { Typed(it) } +
                TYPED_CHARS.filter { it.isLetterOrDigit() }.sortedBy { if (it.isDigit()) 1 else 0 }.map { Typed(it) }
        }

        private val byPref: Map<String, BarKey> by lazy { catalogue.associateBy { it.pref } }

        /** The key a stored name means, or null for one this build does not know. */
        fun fromPref(value: String): BarKey? {
            val v = value.trim()
            byPref[v]?.let { return it }
            if (v == "fn") return Fn
            if (v.startsWith("group_")) return v.removePrefix("group_").takeIf(::validGroupId)?.let(::Group)
            if (v.startsWith("char_")) {
                val c = v.removePrefix("char_").toIntOrNull(16)?.toChar() ?: return null
                return if (c == '/') Slash else byPref["char_" + c.code.toString(16)]
            }
            return null
        }

        /** The key a stored list's entry means: [fromPref], or [Unknown] for a name this build does not know. Null only for a blank entry. */
        fun fromStored(value: String): BarKey? = fromPref(value) ?: value.trim().takeIf { it.isNotEmpty() }?.let(::Unknown)

        /** A group id is short and plain, so it is safe in a stored list and a preference's name. */
        fun validGroupId(id: String): Boolean = id.isNotEmpty() && id.length <= 16 && id.all { it in 'a'..'z' || it in '0'..'9' }

        private fun deskPref(key: DeskKey): String = when (key) {
            DeskKey.PageUp -> "page_up"
            DeskKey.PageDown -> "page_down"
            else -> key.name.lowercase()
        }
    }
}

/**
 * A named panel of keys, opened by its key ([BarKey.Group]) on the bar. [keys] is as stored; [shown]
 * is what the panel draws and settings lists: without the keys this build does not know.
 */
data class KeyGroup(val id: String, val name: String, val keys: List<BarKey>) {
    val key: BarKey.Group get() = BarKey.Group(id)
    val shown: List<BarKey> get() = keys.filter { it !is BarKey.Unknown }
}

/**
 * The groups that come ready to add, off by default but Fn. A preset is a template: the group made
 * from it is the person's own, and a later change here never reaches it.
 */
enum class KeyPreset(val id: String, val title: String, val keys: () -> List<BarKey>) {
    Fn(BarKey.FN_GROUP, "Fn", {
        DeskKey.entries.map { BarKey.Desk(it) } + "|~`\\/-_".map { if (it == '/') BarKey.Slash else BarKey.Typed(it) }
    }),
    Htop("htop", "htop", {
        deskKeys(DeskKey.F1, DeskKey.F10).map { BarKey.Desk(it) } + arrows() +
            listOf(BarKey.Desk(DeskKey.PageUp), BarKey.Desk(DeskKey.PageDown), BarKey.Typed(' '), BarKey.Slash, BarKey.Typed('q'))
    }),
    Vim("vim", "vim", {
        listOf(BarKey.Escape) + ":/?*~".map { if (it == '/') BarKey.Slash else BarKey.Typed(it) } +
            "durowv".map { BarKey.Chord(it) } + arrows()
    }),
    Tmux("tmux", "tmux", {
        listOf<BarKey>(BarKey.Chord('b')) + "cnpd%\"[z".map { BarKey.Typed(it) } + arrows()
    });

    fun group(): KeyGroup = KeyGroup(id, title, keys())

    companion object {
        fun byId(id: String): KeyPreset? = entries.firstOrNull { it.id == id }
    }
}

private fun deskKeys(from: DeskKey, to: DeskKey): List<DeskKey> = DeskKey.entries.subList(from.ordinal, to.ordinal + 1)

private fun arrows(): List<BarKey> = listOf("arrow_left", "arrow_down", "arrow_up", "arrow_right").map { BarKey.Arrow(it) }

/**
 * The keys of each pill in the person's order, and the key groups. Each pill holds a key at most
 * once and only keys that belong in it; the right pill always holds the keyboard key. A group key
 * on the pill always has its group. A key may be on the pill and in groups at once.
 */
data class KeyArrangement(
    val left: List<BarKey> = DEFAULT_LEFT,
    val keys: List<BarKey> = DEFAULT_KEYS,
    val rest: List<BarKey> = DEFAULT_REST,
    val groups: List<KeyGroup> = listOf(KeyPreset.Fn.group()),
) {
    /** [pill]'s keys in order: what the settings list shows. */
    fun order(pill: Pill): List<BarKey> = when (pill) {
        Pill.Left -> left
        Pill.Keys -> keys
        Pill.Rest -> rest
    }

    /**
     * [pill]'s keys the settings list shows, in order: all of them but those this build does not
     * know ([BarKey.Unknown]), which stay stored, in their places, and are neither drawn nor listed.
     */
    fun listed(pill: Pill): List<BarKey> = order(pill).filter { it !is BarKey.Unknown }

    /** [pill]'s keys the bar draws, in order: a group with no keys has no key, as it opens nothing. */
    fun shown(pill: Pill): List<BarKey> =
        if (pill == Pill.Keys) listed(pill).filter { it !is BarKey.Group || group(it.id)?.shown?.isNotEmpty() == true } else listed(pill)

    fun group(id: String): KeyGroup? = groups.firstOrNull { it.id == id }

    /** Whether [key] is on its pill (drawn or not). */
    fun has(key: BarKey): Boolean = key in order(key.pill)

    /**
     * Whether a person can reach [key] on the bar: drawn on a pill, or in a group whose key is.
     * A modifier that cannot be reached is let go, so it never stays held with no key to free it.
     */
    fun isShown(key: BarKey): Boolean {
        val drawn = shown(Pill.Keys) + shown(Pill.Left) + shown(Pill.Rest)
        return key in drawn || groups.any { it.key in drawn && key in it.keys }
    }

    /** [key] put at the end of its pill, if it may go there and is not there yet. */
    fun add(key: BarKey): KeyArrangement {
        if (has(key) || (key is BarKey.Group && group(key.id) == null)) return this
        return withPill(key.pill, order(key.pill) + key)
    }

    /** [key] taken off its pill; the keyboard key always stays. */
    fun remove(key: BarKey): KeyArrangement =
        if (!key.removable || !has(key)) this else withPill(key.pill, order(key.pill) - key)

    /** [key] moved [by] places within its pill (negative is towards the start), kept in bounds. */
    fun move(key: BarKey, by: Int): KeyArrangement = moveTo(key, listed(key.pill).indexOf(key) + by)

    /**
     * [key] put at [index] of the pill's keys the person sees ([listed]), kept in bounds: where a
     * drag lets it go. Keys this build does not know keep the places they have in the stored order.
     */
    fun moveTo(key: BarKey, index: Int): KeyArrangement =
        withPill(key.pill, order(key.pill).reordered(key, index) ?: return this)

    /** The groups as settings lists them: in their keys' order on the bar, then those off it. */
    fun groupsInOrder(): List<KeyGroup> {
        val at = keys.filterIsInstance<BarKey.Group>().map { it.id }
        return groups.sortedBy { at.indexOf(it.id).let { i -> if (i < 0) Int.MAX_VALUE else i } }
    }

    val canAddGroup: Boolean get() = groups.size < MAX_GROUPS

    /** Group [preset] made, its key on the pill after the last group key; an existing one stays as it is. */
    fun addPreset(preset: KeyPreset): KeyArrangement =
        if (group(preset.id) != null || !canAddGroup) this else withGroup(preset.group())

    /** An empty group called [name] made, its key placed as a preset's; [newGroupId] is its id. */
    fun addGroup(name: String): KeyArrangement {
        val clean = cleanName(name) ?: return this
        if (!canAddGroup) return this
        return withGroup(KeyGroup(newGroupId(), clean, emptyList()))
    }

    /** The id the next [addGroup] gives: `c1`, `c2`, ..., the first one free. */
    fun newGroupId(): String = generateSequence(1) { it + 1 }.map { "c$it" }.first { id -> group(id) == null }

    fun renameGroup(id: String, name: String): KeyArrangement {
        val clean = cleanName(name) ?: return this
        return mapGroup(id) { it.copy(name = clean) }
    }

    /** Group [id] gone, and its key off the pill. */
    fun deleteGroup(id: String): KeyArrangement =
        copy(groups = groups.filter { it.id != id }, keys = keys - BarKey.Group(id))

    fun addToGroup(id: String, key: BarKey): KeyArrangement =
        if (!key.inGroups) this else mapGroup(id) { if (key in it.keys) it else it.copy(keys = it.keys + key) }

    fun removeFromGroup(id: String, key: BarKey): KeyArrangement = mapGroup(id) { it.copy(keys = it.keys - key) }

    fun moveInGroup(id: String, key: BarKey, by: Int): KeyArrangement {
        val at = group(id)?.shown?.indexOf(key)?.takeIf { it >= 0 } ?: return this
        return moveInGroupTo(id, key, at + by)
    }

    fun moveInGroupTo(id: String, key: BarKey, index: Int): KeyArrangement = mapGroup(id) { g ->
        g.copy(keys = g.keys.reordered(key, index) ?: return@mapGroup g)
    }

    /** Whether [key] may be added to the key pill ([group] null) or to [group]. */
    fun fits(key: BarKey, group: String?): Boolean =
        if (group == null) key.pill == Pill.Keys && (key !is BarKey.Group || group(key.id) != null) else key.inGroups

    /** The keys the Add keys page of the key pill ([group] null), a small pill or [group] offers. */
    fun catalogue(pill: Pill, group: String? = null): List<BarKey> = when {
        group != null -> BarKey.catalogue.filter { it.inGroups }
        pill == Pill.Left -> BarKey.catalogue.filter { it.pill == Pill.Left }
        pill == Pill.Rest -> BarKey.catalogue.filter { it.pill == Pill.Rest && it.removable }
        else -> BarKey.catalogue.filter { it.pill == Pill.Keys }.let { all ->
            // Groups' keys after the bar's own, as the headings come.
            val own = all.filter { it.kind == KeyKind.Bar }
            own + groupsInOrder().map { it.key } + (all - own.toSet())
        }
    }

    /** The order of the pills, as stored: the keys' names, the left pill's first and the right pill's last. */
    fun storedOrder(): String = (left + keys + rest).joinToString(",") { it.pref }

    /** The keys a bar had by default up to now that are not on their pill (what an older build calls hidden). */
    fun storedHidden(): String = BAR_KEYS_SO_FAR.filter { !has(it) || (it is BarKey.Group && group(it.id) == null) }
        .joinToString(",") { it.pref }

    fun storedGroups(): String = groups.joinToString(",") { it.id }

    fun storedGroupKeys(id: String): String = group(id)?.keys.orEmpty().joinToString(",") { it.pref }

    private fun withPill(pill: Pill, list: List<BarKey>) = when (pill) {
        Pill.Left -> copy(left = list)
        Pill.Keys -> copy(keys = list)
        Pill.Rest -> copy(rest = list)
    }

    private fun mapGroup(id: String, change: (KeyGroup) -> KeyGroup) =
        copy(groups = groups.map { if (it.id == id) change(it) else it })

    private fun withGroup(group: KeyGroup): KeyArrangement {
        val last = keys.indexOfLast { it is BarKey.Group }
        val list = keys.toMutableList().apply { add(if (last < 0) size else last + 1, group.key) }
        return copy(groups = groups + group, keys = list)
    }

    companion object {
        /** The most groups: each is a key on the bar and a row in settings. */
        const val MAX_GROUPS = 8

        /** The longest name a group takes: its key on the bar shows all of it. */
        const val MAX_NAME = 8

        val DEFAULT_LEFT: List<BarKey> get() = listOf(BarKey.CommandPalette, BarKey.ComposeInput)

        /** The key pill as it came, then `- | ~` after the slash, where the bar kept them before it could be arranged. */
        val DEFAULT_KEYS: List<BarKey>
            get() = listOf(BarKey.Escape, BarKey.CtrlC, BarKey.Tab, BarKey.Enter, BarKey.Ctrl, BarKey.Fn, BarKey.Paste, BarKey.Attach, BarKey.Slash) +
                SYMBOL_KEYS
        val DEFAULT_REST: List<BarKey> get() = listOf(BarKey.Arrows, BarKey.Keyboard, BarKey.ResizeOnKeyboard)

        private val SYMBOL_KEYS: List<BarKey> get() = "-|~".map { BarKey.Typed(it) }

        /**
         * Every key the bar has had by default, in its default place - Shift and Alt among them, as
         * they were hidden rather than absent. A key here that a stored order lacks and the stored
         * hidden list does not name came after that order was stored, and goes back in its place.
         * The `- | ~` keys are not here: a bar stored without them had none, and keeps none.
         */
        val BAR_KEYS_SO_FAR: List<BarKey>
            get() = DEFAULT_LEFT + DEFAULT_KEYS.take(5) + listOf(BarKey.Shift, BarKey.Alt) +
                DEFAULT_KEYS.drop(5).filter { it !in SYMBOL_KEYS } + DEFAULT_REST

        fun cleanName(name: String): String? = name.trim().replace(Regex("\\s+"), " ").take(MAX_NAME).trim().ifEmpty { null }

        /**
         * The keys of a stored list, in its order. A name this build does not know is kept as
         * [BarKey.Unknown] when [keepUnknown], so writing the list back loses nothing; a hidden
         * list is read without them, as it only ever names keys a bar has by default.
         */
        private fun parse(list: String?, keepUnknown: Boolean = true): List<BarKey>? =
            list?.split(',')?.mapNotNull { if (keepUnknown) BarKey.fromStored(it) else BarKey.fromPref(it) }?.distinct()

        /**
         * The arrangement as stored. With nothing stored yet ([order] and [hidden] null), it is the
         * bar the person had: Shift and Alt on it if [legacyShift] and [legacyAlt] said so, and C-c
         * off it if [legacyCtrlCHidden]. A stored order keeps its known keys in their pill and drops
         * unknown ones; a default key it lacks that [hidden] does not name - one added since - goes
         * back after the key before it by default; a key [hidden] names is off its pill, as an
         * older version's hidden keys and this one's removed ones both are. With no [groups] stored
         * there is Fn, as it always was.
         */
        fun fromStored(
            order: String?,
            hidden: String?,
            groups: String? = null,
            groupKeys: (String) -> String? = { null },
            groupName: (String) -> String? = { null },
            legacyShift: Boolean = false,
            legacyAlt: Boolean = false,
            legacyCtrlCHidden: Boolean = false,
        ): KeyArrangement {
            val groupList = if (groups == null) {
                listOf(KeyPreset.Fn.group())
            } else {
                groups.split(',').map { it.trim() }.filter(BarKey::validGroupId).distinct().take(MAX_GROUPS).map { id ->
                    val preset = KeyPreset.byId(id)
                    val keys = parse(groupKeys(id))?.filter { it.inGroups } ?: preset?.keys?.invoke().orEmpty()
                    KeyGroup(id, groupName(id)?.let(::cleanName) ?: preset?.title ?: id, keys)
                }
            }
            val ids = groupList.map { it.id }.toSet()
            val off: Set<BarKey> = parse(hidden, keepUnknown = false)?.toSet() ?: buildSet {
                if (!legacyShift) add(BarKey.Shift)
                if (!legacyAlt) add(BarKey.Alt)
                if (legacyCtrlCHidden) add(BarKey.CtrlC)
            }
            val stored = parse(order)
            // A bar with nothing stored starts from every key it has had, `- | ~` after the slash.
            val fresh = BAR_KEYS_SO_FAR.toMutableList().apply { addAll(indexOf(BarKey.Slash) + 1, SYMBOL_KEYS) }
            fun pill(pill: Pill): List<BarKey> {
                val defaults = BAR_KEYS_SO_FAR.filter { it.pill == pill }
                val list = (stored ?: fresh).filter { it.pill == pill }.toMutableList()
                for ((i, key) in defaults.withIndex()) {
                    if (key in list || (key in off && key.removable)) continue
                    val before = defaults.subList(0, i).lastOrNull { it in list }
                    list.add(if (before == null) 0 else list.indexOf(before) + 1, key)
                }
                list.removeAll { (it in off && it.removable) || (it is BarKey.Group && it.id !in ids) }
                return list
            }
            return KeyArrangement(pill(Pill.Left), pill(Pill.Keys), pill(Pill.Rest), groupList)
        }
    }
}

/**
 * This list with [key] moved to [index] among the keys this build knows, kept in bounds; the keys it
 * does not know ([BarKey.Unknown]) stay at the places they have. Null if [key] is not in it.
 */
private fun List<BarKey>.reordered(key: BarKey, index: Int): List<BarKey>? {
    val known = filter { it !is BarKey.Unknown }.toMutableList()
    if (!known.remove(key)) return null
    known.add(index.coerceIn(0, known.size), key)
    val next = known.iterator()
    return map { if (it is BarKey.Unknown) it else next.next() }
}
