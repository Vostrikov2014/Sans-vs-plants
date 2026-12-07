package com.vostrikov.sansvsplants.ui

import com.vostrikov.sansvsplants.core.EnemyKind

/**
 * Every word the player can read, in one place and in Russian.
 *
 * Two reasons the strings do not live inside the screens:
 * - the pixel font is hand-made (see [com.vostrikov.sansvsplants.render.PixelFont]),
 *   so a character that was never drawn is not a typo but a silently invisible letter.
 *   [ALL] lets a unit test walk the whole set and prove every glyph exists;
 * - the layouts measure text in logical units, so the strings and their boxes are
 *   reviewed together instead of one screen at a time.
 *
 * The font only carries capitals, and lowercase folds onto uppercase anyway, so the
 * strings are written the way they are rendered: in capitals.
 */
object Loc {

    // --- title screen -------------------------------------------------------
    const val TITLE_HERO = "САНС"
    const val TITLE_VS = "ПРОТИВ РАСТЕНИЙ"
    const val TITLE_TAGLINE = "СЕРДЦА ТРИ. УКЛОНИСЬ."
    const val MUSIC_ON = "МУЗЫКА ●"
    const val MUSIC_OFF = "МУЗЫКА ×"
    const val SFX_ON = "ЗВУКИ ●"
    const val SFX_OFF = "ЗВУКИ ×"
    const val RECORD_BEST = "РЕКОРД: "
    const val RECORD_WAVE = "ВОЛНА "
    const val RECORD_RUNS = "   ЗАБЕГОВ "
    const val RECORD_KILLS = "   УБИЙСТВ "
    const val VERSION = "ВЕРСИЯ "
    const val CREDIT = "   ИЛЬЯ ©"

    /** The soundtrack is the punchline of this game, so the menu names it out loud. */
    const val THEME = "ИГРАЕТ: МЕГАЛОВАНИЯ"

    // --- how to play --------------------------------------------------------
    const val HOW_TO_TITLE = "КАК ИГРАТЬ"
    const val RULE_MOVE = "ТЯНИ СЛЕВА, ЧТОБЫ ХОДИТЬ ПО ТРАВЕ. ПРЫЖОК - ТОЛЬКО КНОПКОЙ."
    const val RULE_JUMP = "ПРЫЖОК: НОГИ НА ЗЕМЛЕ. ДЕРЖИ - ВЫШЕ, ОТПУСТИ РАНО - ПОСКОК."
    const val RULE_DODGE = "УВОРОТ: РЫВОК СКВОЗЬ СНАРЯД. НЕУЯЗВИМОСТЬ КОРОТКАЯ, ЖДИ ОТКАТА."
    const val RULE_STRIKE = "УДАР: ВЗМАХ КОСТЬЮ. ТРЕТИЙ УДАР В ЦЕПИ - ФИНИШНЫЙ."
    const val RULE_THROW = "БРОСОК: СПОСОБНОСТЬ БЕЛОГО РЕЖИМА. БЬЁТ ТАМ И ОБРАТНО."
    const val RULE_DISARM = "ПОКА КОСТЬ В ПОЛЁТЕ, ТЫ БЕЗ ОРУЖИЯ - ЖДИ ВОЗВРАТА."
    const val RULE_MODE = "РЕЖИМ: КНОПКА ОТКРЫТА, КОГДА ЕСТЬ ВНИМАНИЕ. БЕЙ КОГДА ХОЧЕШЬ."
    const val RULE_STATIONARY = "В СИНЕМ РЕЖИМЕ СТОЯЩЕЕ РАСТЕНИЕ ПОЛУЧАЕТ ДВОЙНОЙ УРОН."
    const val RULE_SKULL = "ЧЕРЕП: В СИНЕМ РЕЖИМЕ ПРИЗОВИ ЧЕРЕП. ОН БЬЁТ ЛУЧОМ."
    const val RULE_BEAM = "ЛУЧ ПРОБИВАЕТ СЕМЕНА И ЛЕПЕСТКИ. ПЛАТИТСЯ ВНИМАНИЕМ."
    // One page row per rule: the tutorial fits seven to a column on a screen 240 units
    // tall, so a fifteenth rule would run past the buttons no matter how small the type.
    // The hearts and their drops therefore share the single rule below - it has to say both
    // what the run starts with and that nothing stops the bank from growing after that.
    const val RULE_HEARTS = "НАЧИНАЕШЬ С ТРЁХ СЕРДЕЦ. КАЖДОЕ С ПОЛЯ - ЖИЗНЬ СВЕРХ."
    const val RULE_LAST_BREATH = "ПОСЛЕДНЕЕ СЕРДЦЕ: СКОРОСТЬ И УРОН ВЫШЕ. ЕЩЁ УДАР - КОНЕЦ."
    const val RULE_SPAWN = "РАСТЕНИЯ ИДУТ СПРАВА. ТРИ ВОЛНЫ, ЗА НИМИ - КОРОЛИ."
    const val RULE_WAVES = "КОНЕЦ ВОЛНЫ - СНАРЯДЫ ИСЧЕЗАЮТ. МЕЖДУ НИМИ ТЫ ХОДИШЬ."

    // --- buttons ------------------------------------------------------------
    const val BTN_FIGHT = "В БОЙ"
    const val BTN_HOW_TO = "КАК ИГРАТЬ"
    const val BTN_BACK = "НАЗАД"
    const val BTN_RETRY = "ЗАНОВО"
    const val BTN_MAIN_MENU = "ГЛАВНОЕ МЕНЮ"
    const val BTN_KEEP_FIGHTING = "БОЙ ДАЛЬШЕ"
    const val BTN_END_RUN = "ЗАВЕРШИТЬ"
    const val BTN_RESUME = "ПРОДОЛЖИТЬ"
    const val BTN_RESTART = "НАЧАТЬ СНОВА"

    // --- battle controls ----------------------------------------------------
    const val BTN_STRIKE = "УДАР"
    const val BTN_THROW = "КОСТЬ"
    const val BTN_BLASTER = "ЧЕРЕП"
    const val BTN_MODE = "РЕЖИМ"
    const val BTN_MODE_EXIT = "ВЫХОД"
    const val BTN_JUMP = "ПРЫЖОК"
    const val BTN_DODGE = "УВОРОТ"

    // --- head-up display ----------------------------------------------------
    const val HUD_SOUL = "СЕРДЦА"
    const val HUD_SOUL_LAST_BREATH = "ВЗДОХ"
    /**
     * The HUD row has three pips and no room for a fourth, so a bank that grew past them is
     * spelled out as a total next to the caption: "СЕРДЦА ×7". See [heartsTotal].
     */
    const val HUD_HEARTS_TIMES = "×"
    const val HUD_LAST_BREATH = "ПОСЛЕДНИЙ ВЗДОХ"
    const val HUD_BLUE = "СИНИЙ"
    const val HUD_MODE_READY = "РЕЖИМ ГОТОВ"
    const val HUD_ATTENTION = "ВНИМАНИЕ"
    const val HUD_BEST = "РЕКОРД "
    const val HUD_COMBO = "СЕРИЯ ×"
    const val HUD_DAMAGE = "УРОН ×"
    // The three kings are three separate fights, so the HUD names whichever one is on the
    // board; the qualifier changes, the word КОРОЛЬ and the whole layout do not.
    const val HUD_KING = "КОРОЛЬ ЦВЕТОВ"
    const val HUD_MAW = "КОРОЛЬ ПАСТЕЙ"
    const val HUD_THORN = "КОРОЛЬ ШИПОВ"
    const val HUD_ENDLESS = "БЕСКОНЕЧНО "
    const val HUD_FINAL_WAVE = "ПОСЛЕДНЯЯ ВОЛНА"
    const val HUD_WAVE = "ВОЛНА "
    const val HUD_ENRAGED = "ЯРОСТЬ"
    const val HUD_NEXT_WAVE = "СЛЕДУЮЩАЯ ВОЛНА"
    const val HUD_INTRO_WAVE = "ВОЛНА 1"

    // --- toasts and popups --------------------------------------------------
    const val TOAST_PLANTS_COMING = "РАСТЕНИЯ ИДУТ"
    const val TOAST_FIGHT = "В БОЙ!"
    const val TOAST_BLUE_MODE = "СИНИЙ РЕЖИМ"
    const val TOAST_ATTENTION_SPENT = "ВНИМАНИЕ НА ИСХОДЕ"
    const val TOAST_WAVE_CLEAR = "ВОЛНА ПРОЙДЕНА"
    const val TOAST_KING_ANGRY = "КОРОЛЬ В ЯРОСТИ"
    /** The word the toast about a slain king ends with; see [kingFalls]. */
    const val KING_FALLEN = "ПОВЕРЖЕН"
    const val TOAST_ENDLESS = "БЕСКОНЕЧНОСТЬ"
    const val POP_STUN = "ОГЛУШЕН"
    const val POP_HEAL = "+СЕРДЦЕ"

    // --- pause / death / victory overlay ------------------------------------
    const val OVERLAY_DEAD = "ДУША РАЗБИТА"
    const val OVERLAY_WON = "ПОБЕДА"
    const val OVERLAY_PAUSED = "ПАУЗА"
    const val STAT_SCORE = "ОЧКИ"
    const val STAT_BEST = "РЕКОРД"
    const val STAT_WAVE = "ВОЛНА"
    const val STAT_KILLS = "УБИЙСТВ"
    const val STAT_HITS = "ПОПАДАНИЙ"
    const val STAT_BEST_COMBO = "ЛУЧШАЯ СЕРИЯ"
    const val STAT_COMBO_PREFIX = "×"
    /** Genitive plural, because the value is a count of hearts and can be any number. */
    const val STAT_HEARTS = "СЕРДЕЦ"
    const val NEW_RECORD = "НОВЫЙ РЕКОРД"

    /**
     * The name of a king: the same two words for all three, so a label measured for one
     * fits the others, and only the qualifier tells the fights apart.
     */
    fun kingName(kind: EnemyKind): String = when (kind) {
        EnemyKind.MAW_KING -> HUD_MAW
        EnemyKind.THORN_KING -> HUD_THORN
        else -> HUD_KING
    }

    /** "КОРОЛЬ ПАСТЕЙ ПОВЕРЖЕН", for whichever of the kings just went down. */
    fun kingFalls(kind: EnemyKind): String = "${kingName(kind)} $KING_FALLEN"

    /** "СЕРДЦА ×7": the caption of the pip row, with the bank it cannot show as pips. */
    fun heartsTotal(total: Int): String = "$HUD_SOUL $HUD_HEARTS_TIMES$total"

    /**
     * Everything above, as one list: the localization test walks it and fails on the
     * first character the font cannot draw. Adding a string here is part of adding it
     * to the game.
     */
    val ALL: List<String> = listOf(
        TITLE_HERO, TITLE_VS, TITLE_TAGLINE, MUSIC_ON, MUSIC_OFF, SFX_ON, SFX_OFF,
        RECORD_BEST, RECORD_WAVE, RECORD_RUNS, RECORD_KILLS, VERSION, CREDIT, THEME,
        HOW_TO_TITLE, RULE_MOVE, RULE_JUMP, RULE_DODGE, RULE_STRIKE, RULE_THROW, RULE_DISARM, RULE_MODE,
        RULE_STATIONARY, RULE_SKULL, RULE_BEAM, RULE_HEARTS, RULE_LAST_BREATH,
        RULE_SPAWN, RULE_WAVES,
        BTN_FIGHT, BTN_HOW_TO, BTN_BACK, BTN_RETRY, BTN_MAIN_MENU, BTN_KEEP_FIGHTING,
        BTN_END_RUN, BTN_RESUME, BTN_RESTART,
        BTN_STRIKE, BTN_THROW, BTN_BLASTER, BTN_MODE, BTN_MODE_EXIT, BTN_JUMP, BTN_DODGE,
        HUD_SOUL, HUD_SOUL_LAST_BREATH, HUD_HEARTS_TIMES, HUD_LAST_BREATH, HUD_BLUE, HUD_MODE_READY,
        HUD_ATTENTION, HUD_BEST,
        HUD_COMBO, HUD_DAMAGE, HUD_KING, HUD_MAW, HUD_THORN, KING_FALLEN,
        HUD_ENDLESS, HUD_FINAL_WAVE, HUD_WAVE,
        HUD_ENRAGED, HUD_NEXT_WAVE, HUD_INTRO_WAVE,
        TOAST_PLANTS_COMING, TOAST_FIGHT, TOAST_BLUE_MODE, TOAST_ATTENTION_SPENT,
        TOAST_WAVE_CLEAR, TOAST_KING_ANGRY, TOAST_ENDLESS, POP_STUN,
        POP_HEAL,
        OVERLAY_DEAD, OVERLAY_WON, OVERLAY_PAUSED, STAT_SCORE, STAT_BEST, STAT_WAVE,
        STAT_KILLS, STAT_HITS, STAT_BEST_COMBO, STAT_COMBO_PREFIX, STAT_HEARTS, NEW_RECORD,
    )
}
