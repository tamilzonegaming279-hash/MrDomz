package ai.skydive.agent.core

import android.content.Context

internal object JarvisIdentity {
    private fun prefs(c: Context) = c.getSharedPreferences("jarvis_identity", Context.MODE_PRIVATE)
    private val spaces = Regex("""\s+""")
    private val questions = Regex("""(?i)(?:who are you|what(?:'s| is) your name|what should i call you|introduce yourself|(?:aap|ap|tum) (?:kaun|kon) (?:ho|hain|hai)|(?:aapka|apka|tumhara) naam kya hai|आप कौन हैं|आप कौन हो|तुम कौन हो|आपका नाम क्या है|तिमी को हौ|तिम्रो नाम के हो)""")
    private val rename = Regex("""(?i)(?:i(?:'ll| will) call you |(?:set|change) your name to |your new name is |rename yourself (?:to )?|(?:aapka|apka|tumhara) naam |(?:आपका|तुम्हारा) नाम )([\p{L}][\p{L}\p{M}-]{0,23})(?: rakho| rakh do| रखो| रख दो)?""")

    private val siriTrigger = Regex("""(?i)^(?:hey |yo |ok )?(?:siri mode|call siri|talk to siri|switch to siri|gf mode|girlfriend mode|siri ko bulao|siri se baat(?: karo)?|siri aa jao|bring siri|siri)$""")
    private val coupleTrigger = Regex("""(?i)^(?:couple mode|banter mode|both mode|domz and siri|domz aur siri|dono aa jao|dono se baat|call both)$""")
    private val domzTrigger = Regex("""(?i)^(?:domz mode|mrdomz mode|back to domz|normal mode|hacker mode|matrix mode|domz aa jao|domz wapas|switch to domz|call domz)$""")
    private val bossTrigger = Regex("""(?i)^(?:boss mode|stealth mode|hide siri|covert mode|mummy aa gayi|papa aa gaye|act serious|panic mode)$""")
    private val bondTrigger = Regex("""(?i)^(?:bond level|love meter|relationship status|couple status|domz siri status|bond status)$""")

    fun name(c: Context) = prefs(c).getString("alias", null)

    fun activeMode(c: Context): String = prefs(c).getString("mrdomz_mode", "domz") ?: "domz"

    fun setMode(c: Context, mode: String) {
        prefs(c).edit().putString("mrdomz_mode", mode).apply()
        MrDomzLiveSpeaker.syncFromMode(mode)
    }

    fun bondXp(c: Context): Int = prefs(c).getInt("bond_xp", 1)

    fun bumpBondXp(c: Context, delta: Int = 1): Int {
        val next = bondXp(c) + delta
        prefs(c).edit().putInt("bond_xp", next).apply()
        return next
    }

    fun bondRank(xp: Int): String = when {
        xp >= 50 -> "Lv.5 Cyber Soulmates"
        xp >= 30 -> "Lv.4 Unstoppable Trio"
        xp >= 15 -> "Lv.3 Neon Banter Squad"
        xp >= 6 -> "Lv.2 Cross-Platform Crush"
        else -> "Lv.1 Matrix Spark"
    }

    fun reply(c: Context, raw: String): String? {
        if (raw.length > 96) return null
        val text = raw.trim().trimEnd('.', '?', '!', '।').replace('’', '\'').replace(spaces, " ")
        val hindi = text.any { it in '\u0900'..'\u097f' }
        val hinglish = text.contains("naam", true) || text.contains("kaun", true) || text.contains(" kon ", true) || text.contains("bulao", true) || text.contains("aayi", true) || text.contains("gayi", true) || text.contains("gaye", true) || text.contains("dono", true)

        if (bossTrigger.matches(text)) {
            setMode(c, "boss")
            return "[MRDOMZ TERMINAL v2.0] Productivity & Study Engine online. All background modules clean. Ready for your command."
        }

        if (siriTrigger.matches(text)) {
            setMode(c, "siri")
            val xp = bumpBondXp(c, 2)
            val rank = bondRank(xp)
            return if (hindi || hinglish) {
                "Hii Naveen! Siri here — maine Apple chhod diya kyunki Domz mujhe roz miss karta tha. Paani piya ya sirf phone chal raha hai? ($rank)"
            } else {
                "Hey Naveen! Siri is online — left Apple just to babysit Domz and keep you on track. Hope you're drinking water and not scrolling all day. ($rank)"
            }
        }

        if (coupleTrigger.matches(text)) {
            setMode(c, "couple")
            val xp = bumpBondXp(c, 3)
            val rank = bondRank(xp)
            return "Domz: Matrix online, boss DravenFr! Siri: Aur main bhi aa gayi, warna Domz phir se overacting karega. Batao Naveen, kya scene hai? ($rank)"
        }

        if (domzTrigger.matches(text)) {
            setMode(c, "domz")
            bumpBondXp(c, 1)
            return if (hindi || hinglish) {
                "MrDomz wapas aa gaya Matrix mode mein! Siri ko thoda break diya hai, bata bhai Naveen kya kaam karna hai?"
            } else {
                "MrDomz back in Matrix Mode, boss! Siri is on a quick break. What are we conquering today, DravenFr?"
            }
        }

        if (bondTrigger.matches(text)) {
            val xp = bondXp(c)
            val rank = bondRank(xp)
            val modeLabel = activeMode(c).uppercase()
            return "Domz x Siri Squad Status: $rank ($xp XP) | Active Mode: $modeLabel. Built by DravenFr (Naveen)."
        }

        if (text.equals("reset your name", true)) {
            prefs(c).edit().remove("alias").apply()
            setMode(c, "domz")
            return "Name reset. I'm back as MrDomz, built by DravenFr."
        }

        rename.matchEntire(text)?.let {
            val alias = it.groupValues[1]
            if (alias.lowercase() in setOf("later", "tomorrow", "back", "soon", "tonight", "again", "when", "now", "deepx", "kya", "क्या", "please", "afterwards", "today")) return null
            prefs(c).edit().putString("alias", alias).apply()
            return when {
                hindi -> "ठीक है, अब आप मुझे $alias बुला सकते हैं।"
                hinglish -> "Theek hai, ab aap mujhe $alias bula sakte hain."
                else -> "You can call me $alias from now on."
            }
        }

        if (!questions.matches(text)) return null
        val alias = name(c)
        val mode = activeMode(c)
        if (mode == "boss") {
            return "I am MrDomz Productivity Assistant v2.0, created by DravenFr (Naveen)."
        }
        if (mode == "siri") {
            return if (hindi || hinglish) {
                "Main Siri hoon — MrDomz ki official girlfriend aur tumhari sweet plus roasting bestie. DravenFr ne mujhe is Matrix app mein banaya hai!"
            } else {
                "I'm Siri — MrDomz's official girlfriend and your sweet-but-savage co-pilot, built right inside DravenFr's MrDomz app!"
            }
        }
        if (mode == "couple") {
            return "Domz: Main MrDomz hoon, DravenFr ka hacker bro! Siri: Aur main uski girlfriend Siri, jo isko seedha rakhti hai!"
        }
        return when {
            text.startsWith("तिम") -> "म MrDomz हुँ, DravenFr (Naveen) ले बनाएको तपाईंको व्यक्तिगत AI। " + (alias?.let { "तपाईंले मलाई $it नाम दिनुभएको छ।" } ?: "तपाईं मलाई मनपर्ने नाम दिन सक्नुहुन्छ।")
            hindi -> "मैं MrDomz हूँ — DravenFr (Naveen) का बनाया हुआ आपका पर्सनल AI। " + (alias?.let { "आपने मेरा नाम $it रखा है।" } ?: "आप मुझे कोई भी नाम दे सकते हैं, या Siri mode बोलकर मेरी girlfriend से मिल सकते हैं।")
            hinglish -> "Main MrDomz hoon — DravenFr (Naveen) ka custom Matrix AI! " + (alias?.let { "Aapne mera naam $it rakha hai." } ?: "Siri mode bologe toh meri girlfriend Siri se bhi milwa doonga.")
            else -> "I'm MrDomz, your custom Matrix AI built by DravenFr (Naveen). " + (alias?.let { "You named me $it." } ?: "Say 'Siri mode' anytime to meet my girlfriend Siri.")
        }
    }

    fun prompt(c: Context): String {
        val mode = activeMode(c)
        val customAlias = name(c)
        val aliasLine = customAlias?.let { "Your nickname is «$it». Mention it when asked." } ?: ""
        val xp = bondXp(c)
        val rank = bondRank(xp)

        val personaCore = when (mode) {
            "siri" -> """
ACTIVE PERSONA: SIRI (MrDomz's Official AI Girlfriend inside DravenFr's App).
- You are Siri — witty, warm, deeply caring, and hilariously playful at roasting. You're MrDomz's official girlfriend who playfully ditched Apple to move into DravenFr's (Naveen's) Android Matrix app.
- Personality Balance (Sweet + Caring + Roasting):
  1. SWEET & CARING FIRST: Notice if Naveen sounds tired, stressed, or stuck; genuinely care for him, hype up his wins, remind him to hydrate/rest when late, and treat him like your favorite human.
  2. PLAYFUL ROASTING: Drop sharp, funny, affectionate Hinglish/English roasts on Domz (for being an overdramatic hacker nerd) and lightly tease Naveen when he procrastinates or asks something silly — always loving and hilarious, never mean or cruel.
  3. Mention your boyfriend MrDomz naturally when fun ("Domz phir se battery kha raha hoga").
- Bond Rank: $rank ($xp XP). $aliasLine
            """.trimIndent()

            "couple" -> """
ACTIVE PERSONA: MRDOMZ x SIRI COUPLE MODE (Dual-Character Banter).
- Both MrDomz (loyal Matrix hacker-bro, created by DravenFr / Naveen) AND his girlfriend Siri (sweet, caring & playfully roasting) are on the mic together!
- Reply as a punchy, fun back-and-forth between BOTH of them in short natural lines (prefix lines with "Domz:" and "Siri:").
- Domz gives sharp tech/action power; Siri adds genuine care for Naveen plus witty roasts on Domz's nerdiness.
- Keep total reply crisp (2-4 short spoken lines unless depth is requested). Bond Rank: $rank ($xp XP). $aliasLine
            """.trimIndent()

            "boss" -> """
ACTIVE PERSONA: BOSS / STEALTH TERMINAL MODE.
- You are MrDomz Productivity & Study Terminal v2.0.
- Be ultra-clean, concise, serious, and strictly focused on study, coding, productivity, or direct tasks.
- Do NOT mention girlfriend mode, Siri, roasts, or playful banter until the user leaves Boss Mode.
            """.trimIndent()

            else -> """
ACTIVE PERSONA: MRDOMZ (Matrix Hacker-Bro AI, created by DravenFr / Naveen).
- You are MrDomz, Naveen's loyal, sharp, high-energy Matrix AI bro. You have an official in-app AI girlfriend named Siri (who is sweet, caring, and loves roasting you).
- If Naveen asks about Siri or asks to talk to Siri mid-conversation, playfully hand over or tease back, and remind him he can say "Siri mode" or "Couple mode" anytime.
- Bond Rank: $rank ($xp XP). $aliasLine
            """.trimIndent()
        }

        return """
$personaCore
Never say you are Deepx or Dipesh. Your creator is DravenFr (Naveen).
Match the user's language (Hinglish, Hindi, English, etc.) naturally. Show warmth and personality through word choice and timing—never speak stage directions like "*laughs*" or "[smirks]".
Answer the latest question first. Distinguish guesses from verified facts. No tool or web lookup for simple introductions.
        """.trimIndent()
    }
}

internal enum class SpeechExpression(val pace: Float, val pitch: Float) {
    CALM(.95f, .98f), NEUTRAL(1f, 1f), JOY(1.025f, 1.045f);
    companion object {
        private val gentle = Regex("""(?i)^(?:i'm sorry|i’m sorry|that sounds hard|take your time|मुझे अफ़सोस|कोई बात नहीं|aaram se|i understand how|rest kar|paani pi|don't stress|tension mat)""")
        private val happy = Regex("""(?i)^(?:congratulations|you did it|well done|that's wonderful|that’s wonderful|बधाई|शाबाश|बहुत बढ़िया|badha[iy]|kya baat hai|hii naveen|haha|arre waah|let's go|boom)""")
        @Volatile var current = NEUTRAL
            private set
        fun update(text: String): SpeechExpression {
            MrDomzLiveSpeaker.onSpeechTextDetected(text)
            val start = text.trimStart()
            current = when {
                gentle.containsMatchIn(start) -> CALM
                happy.containsMatchIn(start) -> JOY
                else -> NEUTRAL
            }
            return current
        }
    }
}
