package com.plusgroup.pos.util

import android.app.Activity
import android.content.Context
import android.text.Editable
import android.text.TextWatcher
import android.view.Menu
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.TextView
import com.plusgroup.pos.R

/**
 * Lang APK a: Kreyòl (ht, lang sous la) oswa Français (fr).
 *
 *  - Tout tèks yo rete ekri an kreyòl nan layout yo ak nan kòd la.
 *  - [apply] pase sou tout ekran an epi tradwi tèks, hint ak contentDescription
 *    ki gen yon tradiksyon nan [FR]. Li kontinye veye: si kòd la chanje yon tèks
 *    apre (ex: "Salut ..." apre rezo a reponn) oswa si yon nouvo liy ajoute nan
 *    yon lis, li tradwi l tou.
 *  - [t] pou tèks ki parèt nan dyalòg, Toast, meni (pa nan ekran an menm).
 *
 * Chwa a sere sou aparèy la (SharedPreferences "plus_lang") — chak ajan chwazi pa l.
 */
object Lang {
    private const val PREFS = "plus_lang"
    private const val KEY = "lang"
    private var current: String? = null

    fun get(ctx: Context): String {
        current?.let { return it }
        val v = ctx.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, "ht") ?: "ht"
        current = if (v == "fr") "fr" else "ht"
        return current!!
    }

    fun isFr(ctx: Context) = get(ctx) == "fr"

    /** Chanje lang lan epi rekonstwi ekran an. */
    fun set(activity: Activity, code: String) {
        val c = if (code == "fr") "fr" else "ht"
        if (c == get(activity)) return
        current = c
        activity.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY, c).apply()
        activity.recreate()
    }

    /** Tradwi yon tèks kreyòl (si lang lan se fransè epi tradiksyon an egziste). */
    fun t(ctx: Context, s: String?): String {
        if (s == null) return ""
        if (get(ctx) != "fr") return s
        return FR[s] ?: FR[s.trim()] ?: s
    }

    /** Menm jan ak t(ctx, s), san context (lang lan deja chaje pa BaseActivity). */
    fun tr(s: String): String {
        if (current != "fr") return s
        return FR[s] ?: FR[s.trim()] ?: s
    }

    /** Tèks ak varyab: tf(ctx, "{a} boul", "a" to 3) */
    fun tf(ctx: Context, template: String, vararg vars: Pair<String, Any?>): String {
        var out = t(ctx, template)
        vars.forEach { (k, v) -> out = out.replace("{$k}", v?.toString() ?: "") }
        return out
    }

    /** Tradwi tit yon meni (PopupMenu). */
    fun menu(ctx: Context, menu: Menu) {
        if (get(ctx) != "fr") return
        for (i in 0 until menu.size()) {
            val item = menu.getItem(i)
            item.title = t(ctx, item.title?.toString())
        }
    }

    // ==================== Ekran an ====================

    /** Tradwi tout yon pyebwa view epi veye chanjman yo. */
    fun apply(root: View?) {
        if (root == null || get(root.context) != "fr") return
        translateTree(root)
    }

    private fun translateTree(v: View) {
        translateView(v)
        if (v is ViewGroup) {
            for (i in 0 until v.childCount) translateTree(v.getChildAt(i))
            // Nouvo view ki ajoute pita (lis fich, liy, seksyon paramèt...)
            v.setOnHierarchyChangeListener(object : ViewGroup.OnHierarchyChangeListener {
                override fun onChildViewAdded(parent: View?, child: View?) { child?.let { translateTree(it) } }
                override fun onChildViewRemoved(parent: View?, child: View?) {}
            })
        }
    }

    private fun translateView(v: View) {
        val ctx = v.context
        v.contentDescription?.toString()?.let { cd -> FR[cd]?.let { v.contentDescription = it } }
        if (v !is TextView) return
        v.hint?.toString()?.let { h -> FR[h]?.let { v.hint = it } }
        if (v is EditText) return // pa janm touche sa moun nan tape
        v.text?.toString()?.let { tx -> (FR[tx] ?: FR[tx.trim()])?.let { v.text = it } }
        if (v.getTag(R.id.tag_lang_watch) == null) {
            v.setTag(R.id.tag_lang_watch, true)
            v.addTextChangedListener(object : TextWatcher {
                private var busy = false
                override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun afterTextChanged(s: Editable?) {
                    if (busy || get(ctx) != "fr") return
                    val raw = s?.toString() ?: return
                    val tr = FR[raw] ?: FR[raw.trim()] ?: translateDynamic(raw) ?: return
                    if (tr == raw) return
                    busy = true
                    v.text = tr
                    busy = false
                }
            })
        }
    }

    /** Kèk tèks ki gen varyab ladan yo (Salut X, X boul…). */
    private fun translateDynamic(s: String): String? {
        PATTERNS.forEach { (re, fr) ->
            val m = re.matchEntire(s) ?: return@forEach
            var out = fr
            m.groupValues.drop(1).forEachIndexed { i, g -> out = out.replace("{$i}", g) }
            return out
        }
        return null
    }

    private val PATTERNS: List<Pair<Regex, String>> = listOf(
        Regex("^Salut (.+)$") to "Salut {0}",
        Regex("^Tiraj disponib \\((\\d+)\\)$") to "Tirages disponibles ({0})",
        Regex("^Version (.+) @PlusGroup$") to "Version {0} @PlusGroup",
        Regex("^(\\d+) boul$") to "{0} boule(s)",
        Regex("^(\\d+) liy$") to "{0} ligne(s)",
        Regex("^(\\d+) fich$") to "{0} fiche(s)",
        Regex("^Fich #(.+)$") to "Fiche #{0}",
        Regex("^(\\d+) sèvè chaje$") to "{0} serveur(s) chargé(s)",
        Regex("^Ap konekte ak (.+)\\.\\.\\.$") to "Connexion à {0}...",
        Regex("^Fich peye: (.+) HTG$") to "Fiche payée : {0} HTG",
        Regex("^Erè: (.+)$") to "Erreur : {0}",
        Regex("^Erè rezo: (.+)$") to "Erreur réseau : {0}",
    )

    // ==================== Tradiksyon fransè ====================
    val FR: Map<String, String> = hashMapOf(
        // Akèy
        "Salut" to "Salut",
        "BALANCE" to "SOLDE",
        "Balance" to "Solde",
        "CRÉDIT DE VENTE" to "CRÉDIT DE VENTE",
        "LIMITE GAIN" to "LIMITE DE GAIN",
        "Illimité" to "Illimité",
        "NOUVEL FICH" to "NOUVELLE FICHE",
        "CHACHE FICH" to "CHERCHER UNE FICHE",
        "FICH MWEN YO" to "MES FICHES",
        "RAPÒ" to "RAPPORTS",
        "PARI" to "PARIS",
        "🎡 JWÈT VITYÈL: ROULETTE · LUCKY 6" to "🎡 JEUX VIRTUELS : ROULETTE · LUCKY 6",
        "Jwèt vityèl" to "Jeux virtuels",
        "Kalite paryaj" to "Type de pari",
        "🎲 6 NIMEWO O AZA" to "🎲 6 NUMÉROS AU HASARD",
        "Miz (HTG)" to "Mise (HTG)",
        "AJOUTE SOU TIKÈ A" to "AJOUTER AU TICKET",
        "Tikè" to "Ticket",
        "Ajoute omwen yon paryaj." to "Ajoutez au moins un pari.",
        "Total miz" to "Mise totale",
        "VANN TIKÈ A" to "VENDRE LE TICKET",
        "Tikè a pa pase" to "Ticket refusé",
        "Tikè vann" to "Ticket vendu",
        "Gen posib (maks)" to "Gain possible (max)",
        "Reenprime" to "Réimprimer",
        "Mete miz la." to "Saisissez la mise.",
        "Pa gen koneksyon. Peze VANN ankò: tikè a p ap double." to "Pas de connexion. Appuyez à nouveau sur VENDRE : le ticket ne sera pas doublé.",
        "KÒD PATAJ: CHAJE YON PARI" to "CODE DE PARTAGE : CHARGER UN PARI",
        "Antre kòd pataj ki sou tikè oswa sou telefòn kliyan an (6 karaktè)." to "Saisissez le code de partage du ticket ou du téléphone du client (6 caractères).",
        "Kòd pataj" to "Code de partage",
        "Chaje" to "Charger",
        "Kòd pataj la gen 6 karaktè (egz. K7M2QX)." to "Le code de partage a 6 caractères (ex. K7M2QX).",
        "Okenn chwa disponib" to "Aucune sélection disponible",
        "Okenn chwa nan kòd sa a pa disponib ankò." to "Aucune sélection de ce code n’est encore disponible.",
        "{n} chwa chaje" to "{n} sélection(s) chargée(s)",
        "Chwa sa yo pa disponib ankò:" to "Ces sélections ne sont plus disponibles :",
        "Pa gen koneksyon." to "Pas de connexion.",
        "Match la fini." to "Match terminé.",
        "Match la deja kòmanse." to "Le match a déjà commencé.",
        "Kòt live yo poko mete ajou." to "Les cotes live ne sont pas encore à jour.",
        "Kòt yo pa disponib pou kounye a." to "Cotes indisponibles pour le moment.",
        "Chwa sa a pa disponib ankò." to "Cette sélection n’est plus disponible.",
        "Match la pa disponib ankò." to "Ce match n’est plus disponible.",
        "Klike sou yon match pou w wè rezilta l." to "Touchez un match pour voir son résultat.",
        "Final" to "Final",
        "Match la fini" to "Match terminé",
        "Match la ap jwe" to "Match en cours",
        "Match la anile" to "Match annulé",
        "Match la poko jwe" to "Match pas encore joué",
        "Ou te jwe" to "Vous avez joué",
        "Kliyan an te parye sou" to "Le client a parié sur",
        "WÈ ESTATISTIK MATCH LA" to "VOIR LES STATISTIQUES DU MATCH",
        "Pa gen navigatè sou aparèy sa a." to "Aucun navigateur sur cet appareil.",
        "GENYEN" to "GAGNÉ",
        "PÈDI" to "PERDU",
        "ANILE (kòt 1)" to "ANNULÉ (cote 1)",
        "AP JWE" to "EN COURS",
        "AP TANN" to "EN ATTENTE",
        "Match" to "Match",
        "Kòt" to "Cote",
        "7 jou" to "7 jours",
        "Pari ou vann yo" to "Vos paris vendus",
        "Pa gen pari pou peryòd sa a." to "Aucun pari pour cette période.",
        "Klike sou yon tikè pou w wè detay li, peye l oswa anile l." to "Touchez un ticket pour voir le détail, le payer ou l’annuler.",
        "Bolèt" to "Loterie",
        "Paramèt" to "Paramètres",
        "Enprime" to "Imprimer",
        "Mesaj" to "Messages",
        "Plis opsyon" to "Plus d’options",
        "Rafrechi" to "Actualiser",
        "PLUS LOTTERIE · PLUS GROUP" to "PLUS LOTTERIE · PLUS GROUP",
        // Meni 3 pwen
        "Tiraj disponib" to "Tirages disponibles",
        "Boul ki sòti" to "Boules sorties",
        "Boul ki soti" to "Boules sorties",
        "Kont" to "Compte",
        "Gwosè ekran" to "Taille d’affichage",
        "Ap konekte..." to "Connexion...",
        "Ap telechaje mizajou a" to "Téléchargement de la mise à jour",
        "Mizajou a pa telechaje" to "La mise à jour n’a pas été téléchargée",
        "Eseye nan navigatè" to "Essayer dans le navigateur",
        "Fichye APK a poko disponib sou sit la. Eseye ankò pita oswa kontakte administratè a." to "Le fichier APK n’est pas encore disponible sur le site. Réessayez plus tard ou contactez l’administrateur.",
        "Telechajman an echwe. Verifye entènèt la epi eseye ankò." to "Le téléchargement a échoué. Vérifiez Internet et réessayez.",
        "Ap tann koneksyon an..." to "En attente de connexion...",
        "Telechajman fini. Klike \"Enstale\"." to "Téléchargement terminé. Touchez « Installer ».",
        "jodi a" to "aujourd’hui",
        "demen" to "demain",
        "nan {n} jou" to "dans {n} jours",
        "Vèsyon esè a prèske fini" to "La version d’essai se termine bientôt",
        "Bolèt sa a se yon esè 7 jou. L ap kanpe otomatikman {q}. Kontakte Plus Group pou n kreye bolèt la nèt." to "Cette borlette est un essai de 7 jours. Elle s’arrêtera automatiquement {q}. Contactez Plus Group pour créer la borlette définitive.",
        "Rele" to "Appeler",
        "Vèsyon APK" to "Version APK",
        "Ap tcheke mizajou..." to "Recherche de mise à jour...",
        "Pa ka tcheke mizajou kounye a. Verifye entènèt la." to "Impossible de vérifier les mises à jour. Vérifiez Internet.",
        "Ou gen dènye vèsyon an ({v})." to "Vous avez la dernière version ({v}).",
        "Gen yon nouvo vèsyon Plus Lotterie:" to "Une nouvelle version de Plus Lotterie est disponible :",
        "Vèsyon ou genyen an:" to "Votre version :",
        "Mizajou sa a obligatwa pou w kontinye vann." to "Cette mise à jour est obligatoire pour continuer à vendre.",
        "Nouvo mizajou disponib" to "Nouvelle mise à jour disponible",
        "TELECHAJE" to "TÉLÉCHARGER",
        "METE AJOU" to "METTRE À JOUR",
        "Vèsyon" to "Version",
        "Met aplikasyon an ajou." to "Mettez l'application à jour.",
        "Met aplikasyon an ajou pou w kontinye vann." to "Mettez l'application à jour pour continuer à vendre.",
        "Pèmèt \"Enstale aplikasyon enkoni\" pou Plus Lotterie, epi klike METE AJOU ankò." to "Autorisez « Installer des applis inconnues » pour Plus Lotterie, puis touchez METTRE À JOUR à nouveau.",
        "Pita" to "Plus tard",
        "Pèmèt \"Enstale aplikasyon enkoni\" pou Plus Lotterie, epi klike TELECHAJE ankò." to "Autorisez « Installer des applis inconnues » pour Plus Lotterie, puis touchez TÉLÉCHARGER à nouveau.",
        "Mizajou APK" to "Mise à jour APK",
        "Mizajou a ap telechaje... Gade notifikasyon an." to "Téléchargement de la mise à jour... Voir la notification.",
        "Resi an 2 kolòn (ekonomize papye)" to "Reçu sur 2 colonnes (économise le papier)",
        "AKTIF ✓" to "ACTIF ✓",
        "Fich yo ap enprime sou 2 kolòn." to "Les fiches seront imprimées sur 2 colonnes.",
        "Fich yo ap enprime sou 1 kolòn." to "Les fiches seront imprimées sur 1 colonne.",
        "Dekonekte" to "Se déconnecter",
        "Lang / Langue" to "Langue / Lang",
        // Login
        "Jwe, Tcheke, Genyen !" to "Jouez, Vérifiez, Gagnez !",
        "CHAJE SÈVÈ" to "CHARGER LES SERVEURS",
        "AP CHAJE..." to "CHARGEMENT...",
        "Konekte" to "Se connecter",
        "KONEKTE" to "SE CONNECTER",
        "Ap konekte..." to "Connexion...",
        "Mete idantifyan ak modpas ou." to "Saisissez votre identifiant et votre mot de passe.",
        "Antre idantifyan ak modpas ou." to "Saisissez votre identifiant et votre mot de passe.",
        "Idantifyan" to "Identifiant",
        "Modpas" to "Mot de passe",
        "Sèvè :" to "Serveur :",
        "Chwazi sèvè ou" to "Choisissez votre serveur",
        "Pa t ka chaje lis sèvè yo. Verifye entènèt la epi eseye ankò." to "Impossible de charger la liste des serveurs. Vérifiez Internet et réessayez.",
        "Pa t ka verifye aparèy la. Verifye entènèt ou epi eseye ankò." to "Impossible de vérifier l’appareil. Vérifiez Internet et réessayez.",
        // Ekran yo
        "Retounen" to "Retour",
        "Mes fiches" to "Mes fiches",
        "Debut" to "Début",
        "Fin" to "Fin",
        "Chèche" to "Rechercher",
        "Rechercher fiche" to "Rechercher une fiche",
        "Entrer Ticket" to "Saisir le ticket",
        "Scan" to "Scanner",
        "Rapport" to "Rapport",
        "Enprime rapò" to "Imprimer le rapport",
        "Partiel" to "Partiel",
        "F.Tirage" to "F.Tirage",
        "F.Gagnant" to "F.Gagnant",
        "F.Eliminer" to "F.Éliminer",
        "Trasact.." to "Transact..",
        "De" to "Du",
        "Tiraj" to "Tirage",
        "Tirage" to "Tirage",
        "Total mise" to "Total des mises",
        "Total gain" to "Total des gains",
        "Rapport partiel" to "Rapport partiel",
        "Rapport fin tirage" to "Rapport de fin de tirage",
        "Fiche vendu" to "Fiches vendues",
        "Fiche gagnant" to "Fiches gagnantes",
        "Fich elimine" to "Fiches éliminées",
        "Fich Elimine" to "Fiches éliminées",
        "Pa gen fich pou peryòd sa a." to "Aucune fiche pour cette période.",
        // Nouvèl fich
        "Efase tout" to "Tout effacer",
        "Pataje" to "Partager",
        "Boul" to "Boule",
        "Kòb" to "Montant",
        "Boul la" to "La boule",
        "Pri" to "Prix",
        "Pri pou chak boul" to "Prix par boule",
        "Pri pou chak liy" to "Prix par ligne",
        "Antre" to "Entrer",
        "Revè" to "Revers",
        "Maryaj" to "Mariage",
        "MARYAJ GRATIS" to "MARIAGES GRATUITS",
        "CHWAZI TIRAJ" to "CHOISIR LE TIRAGE",
        "CHWAZI TIRAJ (youn oswa plizyè)" to "CHOISIR LE(S) TIRAGE(S)",
        "CHWAZI KATEGORI" to "CHOISIR LA CATÉGORIE",
        "Chanje kategori" to "Changer de catégorie",
        "Modifye pri" to "Modifier le prix",
        "Efase liy" to "Supprimer la ligne",
        "Total: 0.00" to "Total : 0.00",
        "Chwazi yon Tiraj anvan ou ka vann" to "Choisissez un tirage avant de vendre",
        "Chwazi yon tiraj anvan" to "Choisissez d’abord un tirage",
        "Antre yon nimewo" to "Saisissez un numéro",
        "Antre pri a anvan" to "Saisissez d’abord le prix",
        "Antre yon pri valab" to "Saisissez un prix valide",
        "Nimewo dwe 2, 3, 4, oswa 5 chif" to "Le numéro doit avoir 2, 3, 4 ou 5 chiffres",
        "Antre yon nimewo 4 chif pou Loto4" to "Saisissez un numéro à 4 chiffres pour le Loto4",
        "Antre yon nimewo 5 chif pou Loto5" to "Saisissez un numéro à 5 chiffres pour le Loto5",
        "Antre 4 chif (egzanp 2532) pou Mariage" to "Saisissez 4 chiffres (ex. 2532) pour un mariage",
        "Tape 4 chif (Loto4) oswa 5 chif (Loto5)" to "Tapez 4 chiffres (Loto4) ou 5 chiffres (Loto5)",
        "Ajoute omwen 2 boul borlette anvan" to "Ajoutez d’abord au moins 2 boules borlette",
        "Ajoute omwen yon liy anvan w enprime" to "Ajoutez au moins une ligne avant d’imprimer",
        "Ou pa koche okenn opsyon" to "Aucune option cochée",
        "Pa gen liy pou enprime" to "Aucune ligne à imprimer",
        "Pa gen anyen pou enprime" to "Rien à imprimer",
        "Pa gen liy." to "Aucune ligne.",
        "Pa gen jwèt disponib" to "Aucun jeu disponible",
        "Pa gen kategori jwèt disponib" to "Aucune catégorie de jeu disponible",
        "Pa gen tiraj ouvè kounye a" to "Aucun tirage ouvert en ce moment",
        "Pa gen tiraj ouvè kounye a." to "Aucun tirage ouvert en ce moment.",
        "Pa t ka chaje tiraj yo. Verifye entènèt la." to "Impossible de charger les tirages. Vérifiez Internet.",
        "Ap chache tiraj yo..." to "Chargement des tirages...",
        "Revè: boul 2 chif sèlman (egz. 35 → 53)" to "Revers : boules à 2 chiffres seulement (ex. 35 → 53)",
        "Fich enprime avèk siksè!" to "Fiche imprimée avec succès !",
        "Fich voye bay enprimant lan" to "Fiche envoyée à l’imprimante",
        "Fich sa a te deja vann — n ap enprime l." to "Cette fiche est déjà vendue — impression en cours.",
        "Enprimant pa konekte." to "Imprimante non connectée.",
        "Enprimant pa konekte toujou" to "Imprimante toujours non connectée",
        "Fich chaje — ajoute/retire liy si w vle, epi enprime" to "Fiche chargée — ajoutez/retirez des lignes puis imprimez",
        "Yon sèl tiraj pa fich (Double tiraj fèmen)" to "Un seul tirage par fiche (double tirage désactivé)",
        "Tèks fich la kopye" to "Texte de la fiche copié",
        "Vire (3212 → 1232…)" to "Inverser (3212 → 1232…)",
        "Ak revè yo (3212 → 3221, 2312, 2321)" to "Avec les revers (3212 → 3221, 2312, 2321)",
        "Ak revè yo (32*12 → 32*21, 23*12, 23*21)" to "Avec les revers (32*12 → 32*21, 23*12, 23*21)",
        "Byento" to "Bientôt",
        "Fich ou t ap fè a retounen ({n} boul)." to "Votre fiche en cours a été restaurée ({n} boules).",
        "Kont mwen" to "Mon compte",
        "Balans ou" to "Votre solde",
        "Vant total (depi kòmansman): " to "Ventes totales (depuis le début) : ",
        "Pa disponib" to "Indisponible",
        "Fich vann" to "Fiches vendues",
        "Vant" to "Ventes",
        "Komisyon ou" to "Votre commission",
        "Fich ganyan" to "Fiches gagnantes",
        "Lo pou peye" to "Lots à payer",
        "Deja peye" to "Déjà payé",
        "Rete pou peye" to "Reste à payer",
        "Depo" to "Dépôt",
        "Retrè" to "Retrait",
        "Benefis" to "Bénéfice",
        "Pèt" to "Perte",
        "Mwa sa a" to "Ce mois-ci",
        "Pou detay: Rapò → F.TIRAGE / F.GAGNANT." to "Pour le détail : Rapport → F.TIRAGE / F.GAGNANT.",
        "Pa t ka chaje kont lan. Verifye entènèt la." to "Impossible de charger le compte. Vérifiez Internet.",
        "Tiraj jodi a" to "Tirages du jour",
        "{n} ouvè" to "{n} ouverts",
        "Pa gen tiraj jodi a. Kontakte administratè a." to "Aucun tirage aujourd'hui. Contactez l'administrateur.",
        "OUVÈ" to "OUVERT",
        "POKO LOUVRI" to "PAS ENCORE OUVERT",
        "TIRE" to "TIRÉ",
        "FÈMEN" to "FERMÉ",
        "Lè louvri" to "Ouverture",
        "Lè fèmen" to "Fermeture",
        "Fèmen nan {t}" to "Ferme dans {t}",
        "Ap louvri nan {t}" to "Ouvre dans {t}",
        // Fich / detay
        "Fich" to "Fiche",
        "Fich pa jwenn" to "Fiche introuvable",
        "Elimine fich la?" to "Éliminer la fiche ?",
        "Wi, elimine l" to "Oui, l’éliminer",
        "Fich la pa ka elimine" to "Impossible d’éliminer la fiche",
        "Peye fich la?" to "Payer la fiche ?",
        "Wi, peye" to "Oui, payer",
        "Fich la pa ka peye" to "Impossible de payer la fiche",
        "Fich la pa vann" to "Fiche non vendue",
        "Eskane QR ki sou fich la, oswa tape nimewo fich la." to "Scannez le QR de la fiche ou tapez son numéro.",
        "Antre nimewo fich la, oswa peze SCAN" to "Saisissez le numéro de fiche ou appuyez sur SCAN",
        "A paye" to "À payer",
        "ENPÒTAN" to "IMPORTANT",
        // Rezilta / mesaj
        "Rezilta tiraj yo" to "Résultats des tirages",
        "Jodi a" to "Aujourd’hui",
        "Yè" to "Hier",
        "7 jou" to "7 jours",
        "1e lo" to "1er lot",
        "2e lo" to "2e lot",
        "3e lo" to "3e lot",
        "Maten" to "Matin",
        "Midi" to "Midi",
        "Swa" to "Soir",
        "Bwat mesaj" to "Messagerie",
        "Mesaj bank ou a" to "Messages de votre banque",
        "Pa gen mesaj pou kounye a." to "Aucun message pour le moment.",
        "Pa t ka chaje mesaj yo.\nVerifye entènèt la." to "Impossible de charger les messages.\nVérifiez Internet.",
        "Pa t ka chaje rezilta yo.\nVerifye entènèt la epi peze ↻." to "Impossible de charger les résultats.\nVérifiez Internet puis appuyez sur ↻.",
        // Paramèt / Enprimant
        "Kont $" to "Compte $",
        "Mizajou" to "Mise à jour",
        "Enprimant" to "Imprimante",
        "Konfigire enprimant ou epi teste l." to "Configurez votre imprimante puis testez-la.",
        "Enprimant: ap konekte..." to "Imprimante : connexion...",
        "Chwazi enprimant Bluetooth" to "Choisir une imprimante Bluetooth",
        "Tès enprimant" to "Tester l’imprimante",
        "Pa gen aparèy Bluetooth pè. Al nan Paramèt > Bluetooth pou pè enprimant ou anvan." to "Aucun appareil Bluetooth appairé. Allez dans Paramètres > Bluetooth pour appairer votre imprimante.",
        "Rapò voye bay enprimant lan" to "Rapport envoyé à l’imprimante",
        "Piti" to "Petit",
        "Trè piti" to "Très petit",
        "Nòmal" to "Normal",
        "Gwo" to "Grand",
        // Dyalòg
        "Fèmen" to "Fermer",
        "Anile" to "Annuler",
        "Ajoute" to "Ajouter",
        "Non" to "Non",
        "OK" to "OK",
        "Wi, dekonekte" to "Oui, déconnecter",
        "Ou vle dekonekte sou aparèy sa a?" to "Voulez-vous vous déconnecter de cet appareil ?",
        // Kont
        "Non konplè" to "Nom complet",
        "Bank" to "Banque",
        "Succursal" to "Succursale",
        "Sikisal" to "Succursale",
        "Estati" to "Statut",
        "Total vant" to "Total des ventes",
        "Crédit de vente" to "Crédit de vente",
        "Limite gain" to "Limite de gain",
        "Pourcentage" to "Pourcentage",
        "Device id" to "Device ID",
        "Version : 1.0.0 @PlusGroup" to "Version : 1.0.0 @PlusGroup",
        // Kado fèt fen ane (sql/093)
        "Kado fèt ou" to "Votre cadeau",
        "Jwaye Nwèl & bòn ane" to "Joyeux Noël & bonne année",
        "Mèsi pou travay ou ane sa a! Gen yon kado k ap tann ou. Chak ajan jwenn sa l merite." to "Merci pour votre travail cette année ! Un cadeau vous attend. Chaque agent reçoit ce qu’il mérite.",
        "Peze bwat la pou louvri l" to "Touchez la boîte pour l’ouvrir",
        "Bwat kado a ap louvri {d}." to "Le cadeau s’ouvrira le {d}.",
        "Louvri kado a" to "Ouvrir le cadeau",
        "Ap louvri..." to "Ouverture...",
        "Pa ka louvri kado a kounye a. Eseye ankò." to "Impossible d’ouvrir le cadeau pour le moment. Réessayez.",
        "Lajan NatCash" to "Argent NatCash",
        "Minit Natcom" to "Minutes Natcom",
        "Pou bon vandè yo" to "Pour les bons vendeurs",
        "Yon ti bizou" to "Un petit bisou",
        "Pou tout ajan" to "Pour tous les agents",
        "Bravo! Ou genyen minit Natcom." to "Bravo ! Vous gagnez des minutes Natcom.",
        "Bòn ane 2027!" to "Bonne année 2027 !",
        "Mete seryozite nan kontwòl rapò w ap remèt la." to "Soyez sérieux dans le contrôle des rapports que vous remettez.",
        "Yon rapò klè ak kòb kòrèk chak jou se sa ki bati konfyans ak bolèt ou a. Nou konte sou ou pou 2027." to "Un rapport clair et un montant exact chaque jour, c’est ce qui bâtit la confiance avec votre loterie. Nous comptons sur vous en 2027.",
        "Yon ti bizou pou ou!" to "Un petit bisou pour vous !",
        "Mwen konprann" to "J’ai compris",
        "Mèsi!" to "Merci !",
        "Plis pase 100 000 goud ap distribiye bay tout vandè ki ap travay sou sistèm Plus Lotterie a atravè tout peyi a." to "Plus de 100 000 gourdes distribuées à tous les vendeurs qui travaillent sur Plus Lotterie à travers tout le pays.",
        "3 pi gwo vandè yo" to "Les 3 meilleurs vendeurs",
        "PLUS GROUP swete w yon bèl fèt ak yon ane 2027 plen lapè, lasante ak bon vant. Mèsi pou travay ou ane sa a!" to "PLUS GROUP vous souhaite de belles fêtes et une année 2027 pleine de paix, de santé et de bonnes ventes. Merci pour votre travail cette année !",
            "Felisitasyon! Ou se youn pami gayan ki ap benefisye nan 100 000 goud Plus Lotterie ap bay la." to "Félicitations ! Vous faites partie des gagnants des 100 000 gourdes offertes par Plus Lotterie.",
        "ID kado:" to "ID cadeau :",
        "Fè yon screenshot ekran sa a epi kenbe ID sa a." to "Faites une capture de cet écran et gardez cet ID.",
        "Bonjou PLUS GROUP, mwen genyen kado fèt la. ID: {c}" to "Bonjour PLUS GROUP, j’ai gagné le cadeau des fêtes. ID : {c}",
        "✅ Ou te deja resevwa kado sa a. Mèsi!" to "✅ Vous avez déjà reçu ce cadeau. Merci !",
        "✓ Nou resevwa enfòmasyon w yo. PLUS GROUP ap voye kado a ba ou." to "✓ Nous avons reçu vos informations. PLUS GROUP va vous envoyer le cadeau.",
        "Korije enfòmasyon yo" to "Corriger les informations",
        "Mete nimewo NatCash ou ak non konplè w pou nou ka voye kado a ba ou." to "Entrez votre numéro NatCash et votre nom complet pour que nous puissions vous envoyer le cadeau.",
        "Mete nimewo Natcom ou ak non konplè w pou nou ka voye minit yo ba ou." to "Entrez votre numéro Natcom et votre nom complet pour que nous puissions vous envoyer les minutes.",
        "Non ak siyati" to "Prénom et nom",
        "Nimewo NatCash" to "Numéro NatCash",
        "Nimewo Natcom" to "Numéro Natcom",
        "Voye" to "Envoyer",
        "Ap voye..." to "Envoi...",
        "Pa ka voye enfòmasyon yo. Eseye ankò." to "Impossible d’envoyer les informations. Réessayez.",
            "10 gayan o aza" to "10 gagnants au hasard",
    )
}
