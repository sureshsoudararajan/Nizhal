package com.nizhal.gallery.core.media.ocr

data class OcrLanguagePack(
    val code: String,
    val englishName: String,
    val nativeName: String,
    val sizeBytes: Long,
    val sha256: String,
    val isBundled: Boolean = false
) {
    val fileName: String get() = "$code.traineddata"
    val downloadUrl: String get() = "${OcrLanguageCatalog.TESSDATA_FAST_BASE_URL}/$fileName"
}

/**
 * Complete catalog of 125 Tesseract tessdata_fast language packs pinned to an immutable commit
 * with verified byte sizes and SHA-256 checksums. Only English (`eng`) is bundled in the APK.
 */
object OcrLanguageCatalog {
    const val BUNDLED_LANGUAGE_CODE = "eng"
    const val TAMIL_LANGUAGE_CODE = "tam"
    const val TESSDATA_FAST_COMMIT = "87416418657359cb625c412a48b6e1d6d41c29bd"
    const val TESSDATA_FAST_BASE_URL =
        "https://raw.githubusercontent.com/tesseract-ocr/tessdata_fast/$TESSDATA_FAST_COMMIT"

    val languages: List<OcrLanguagePack> = TESSDATA_PACK_LIST
    private val byCode: Map<String, OcrLanguagePack> = TESSDATA_PACK_LIST.associateBy { it.code }
    fun findByCode(code: String): OcrLanguagePack? = byCode[code]
}

private val TESSDATA_PACK_LIST: List<OcrLanguagePack> = listOf(
    OcrLanguagePack(
        code = "eng",
        englishName = "English",
        nativeName = "English",
        sizeBytes = 4113088L,
        sha256 = "7d4322bd2a7749724879683fc3912cb542f19906c83bcc1a52132556427170b2",
        isBundled = true
    ),
    OcrLanguagePack(
        code = "tam",
        englishName = "Tamil",
        nativeName = "தமிழ்",
        sizeBytes = 3237963L,
        sha256 = "d02fbec24be4b07e32e80d0ccfc3b6b67a3c5d61c9d0a7c8532677990912c6ec"
    ),
    OcrLanguagePack(
        code = "afr",
        englishName = "Afrikaans",
        nativeName = "Afrikaans",
        sizeBytes = 2652786L,
        sha256 = "126d480bfae95be2a911ed4916465e27bde75fea2da631e21b96762e5f239646"
    ),
    OcrLanguagePack(
        code = "sqi",
        englishName = "Albanian",
        nativeName = "Shqip",
        sizeBytes = 1874705L,
        sha256 = "1d89621d9afe8ddf35b403ecf8951edea52c3a960d241f287b1a7b2c5ba8daac"
    ),
    OcrLanguagePack(
        code = "amh",
        englishName = "Amharic",
        nativeName = "አማርኛ",
        sizeBytes = 5470094L,
        sha256 = "3ec3311833a108e07d58a1152b00c0cf1848752e4f85769d46e8ca2b718a2ccc"
    ),
    OcrLanguagePack(
        code = "ara",
        englishName = "Arabic",
        nativeName = "العربية",
        sizeBytes = 1432056L,
        sha256 = "e3206d3dc87fd50c24a0fb9f01838615911d25168f4e64415244b67d2bb3e729"
    ),
    OcrLanguagePack(
        code = "hye",
        englishName = "Armenian",
        nativeName = "Հայերեն",
        sizeBytes = 3463717L,
        sha256 = "b701d0d95799a716143dedb0197504e56f27a1bb133d6607ff5778c6988cb67c"
    ),
    OcrLanguagePack(
        code = "asm",
        englishName = "Assamese",
        nativeName = "অসমীয়া",
        sizeBytes = 2045427L,
        sha256 = "299c7f6135ac72ca4820d4c39e3cf65b32b24127fc78c4938d11153adbb9fa77"
    ),
    OcrLanguagePack(
        code = "aze_cyrl",
        englishName = "Azerbaijani (Cyrillic)",
        nativeName = "Азәрбајҹан",
        sizeBytes = 1943672L,
        sha256 = "2e96ab67817819e14a3a2d6250261130457c8e78dde3077841ab391fe003551c"
    ),
    OcrLanguagePack(
        code = "aze",
        englishName = "Azerbaijani (Latin)",
        nativeName = "Azərbaycan",
        sizeBytes = 3524799L,
        sha256 = "a365310848aecb739f19369cb3831d4660fcd9345d798e91a3042455f9ccc9f0"
    ),
    OcrLanguagePack(
        code = "eus",
        englishName = "Basque",
        nativeName = "Euskara",
        sizeBytes = 5175921L,
        sha256 = "40e7418296c355d9fd9ca843d115c51e740089e576e887443e61704823cd6624"
    ),
    OcrLanguagePack(
        code = "bel",
        englishName = "Belarusian",
        nativeName = "Беларуская",
        sizeBytes = 3692098L,
        sha256 = "9c6668a0b202f3dcfe074b64620d108e1902ca7498a40b5a11b4a3da6112d58f"
    ),
    OcrLanguagePack(
        code = "ben",
        englishName = "Bengali",
        nativeName = "বাংলা",
        sizeBytes = 855841L,
        sha256 = "31163084c279aaebd376216f0c3d5c17ad4b5fee8db49dae79c20000b5de5964"
    ),
    OcrLanguagePack(
        code = "bos",
        englishName = "Bosnian",
        nativeName = "Bosanski",
        sizeBytes = 2498242L,
        sha256 = "6cc8cc87cf1afbfa6a41febb725dbadb14bed96a46685906440a6eb8a7892f04"
    ),
    OcrLanguagePack(
        code = "bre",
        englishName = "Breton",
        nativeName = "Brezhoneg",
        sizeBytes = 6335007L,
        sha256 = "db8b31f76b986d63b82dfff9e84e252bf5f7dc53d9128167aaab18b3ec96dd49"
    ),
    OcrLanguagePack(
        code = "bul",
        englishName = "Bulgarian",
        nativeName = "Български",
        sizeBytes = 1675212L,
        sha256 = "aebc9b0fcc8cfaf8a9f38a02bb7b85052bd850744696a2c11cf0081820e5b21e"
    ),
    OcrLanguagePack(
        code = "mya",
        englishName = "Burmese",
        nativeName = "မြန်မာဘာသာ",
        sizeBytes = 4640561L,
        sha256 = "02aa6c25cfe9e583fa7b5d4131eac948f962308983f0f397df077dea58212b03"
    ),
    OcrLanguagePack(
        code = "cat",
        englishName = "Catalan",
        nativeName = "Català",
        sizeBytes = 1146012L,
        sha256 = "250db73cd5b380d2798581295dc12f20d0828cdb335a65d833d12dfdbf57117d"
    ),
    OcrLanguagePack(
        code = "ceb",
        englishName = "Cebuano",
        nativeName = "Sinugboanon",
        sizeBytes = 716214L,
        sha256 = "346a39de801495c93ece6656d018d7d19d298af7db42d82ebae99dfe8ee14961"
    ),
    OcrLanguagePack(
        code = "chr",
        englishName = "Cherokee",
        nativeName = "ᏣᎳᎩ",
        sizeBytes = 374944L,
        sha256 = "a4da60d844ebb9dbaeb8843a92290083c1fd275b167fc9c9686d790ccd311fab"
    ),
    OcrLanguagePack(
        code = "chi_sim",
        englishName = "Chinese (Simplified)",
        nativeName = "简体中文",
        sizeBytes = 2469156L,
        sha256 = "a5fcb6f0db1e1d6d8522f39db4e848f05984669172e584e8d76b6b3141e1f730"
    ),
    OcrLanguagePack(
        code = "chi_sim_vert",
        englishName = "Chinese (Simplified, Vertical)",
        nativeName = "简体中文（竖排）",
        sizeBytes = 1927902L,
        sha256 = "20590de84725bab69cde93bd6e8ed360a13cc5421a7e7364ddeb93e9af53d6da"
    ),
    OcrLanguagePack(
        code = "chi_tra",
        englishName = "Chinese (Traditional)",
        nativeName = "繁體中文",
        sizeBytes = 2366642L,
        sha256 = "529c5b5797d64b126065cd55f2bb4c7fd7b15790798091b1ff259941a829330b"
    ),
    OcrLanguagePack(
        code = "chi_tra_vert",
        englishName = "Chinese (Traditional, Vertical)",
        nativeName = "繁體中文（豎排）",
        sizeBytes = 1824756L,
        sha256 = "1df02a4b210e5c217b783819538b63e9dfe6904e2b5e53b62664f1b9f7a989d0"
    ),
    OcrLanguagePack(
        code = "cos",
        englishName = "Corsican",
        nativeName = "Corsu",
        sizeBytes = 2299099L,
        sha256 = "018952d1b4b3d4fd6ee5ebbacf90603c9cef6221951359937c274fe1f190f8d3"
    ),
    OcrLanguagePack(
        code = "hrv",
        englishName = "Croatian",
        nativeName = "Hrvatski",
        sizeBytes = 4103348L,
        sha256 = "9e515d9832ce259dbab550b1cc6b998f8b929faf2edacaaca981b05adb130571"
    ),
    OcrLanguagePack(
        code = "ces",
        englishName = "Czech",
        nativeName = "Čeština",
        sizeBytes = 3795684L,
        sha256 = "934bcaf97ef3348413263331131c9fa7f55f30db333c711929c124fb635f7e1b"
    ),
    OcrLanguagePack(
        code = "dan",
        englishName = "Danish",
        nativeName = "Dansk",
        sizeBytes = 2580059L,
        sha256 = "acb1fd074487a31d1294fcdfd7d7c673467ffd8aeacb2ccd61ebcbf04eb4e2fa"
    ),
    OcrLanguagePack(
        code = "div",
        englishName = "Divehi",
        nativeName = "ދިވެހި",
        sizeBytes = 1774535L,
        sha256 = "06051412588963b34b663cc59a468dbf10753329f015ccd574ee711e8c6b84c3"
    ),
    OcrLanguagePack(
        code = "nld",
        englishName = "Dutch",
        nativeName = "Nederlands",
        sizeBytes = 6050296L,
        sha256 = "ced0e5e046a84c908a6aa7accbef9a232c4a5d9a8276691b81c6ee64d02963f6"
    ),
    OcrLanguagePack(
        code = "dzo",
        englishName = "Dzongkha",
        nativeName = "རྫོང་ཁ",
        sizeBytes = 449596L,
        sha256 = "364d244fad3f8d4438c9f7ee7642b9b876a4620cf76c0115619b979d6bfef1fa"
    ),
    OcrLanguagePack(
        code = "enm",
        englishName = "English, Middle (1100-1500)",
        nativeName = "Middle English",
        sizeBytes = 3101551L,
        sha256 = "d312ab5aafc9f99a78082c75e035b0873d2da6cb6d95cde03e219c1b26750034"
    ),
    OcrLanguagePack(
        code = "epo",
        englishName = "Esperanto",
        nativeName = "Esperanto",
        sizeBytes = 4728393L,
        sha256 = "71181a6a07af3812aeedfa1aa993623424f4b8a6aac3e271b36ec11774e674d9"
    ),
    OcrLanguagePack(
        code = "est",
        englishName = "Estonian",
        nativeName = "Eesti",
        sizeBytes = 4458101L,
        sha256 = "515d4a773682b286369511e83fe412bcff16a92a886f99c761c1d760a7e30456"
    ),
    OcrLanguagePack(
        code = "fao",
        englishName = "Faroese",
        nativeName = "Føroyskt",
        sizeBytes = 3439772L,
        sha256 = "0ed46203c283c952b7de0530d1c6e6ac9a25a79773fb89cadd149275ffea9a80"
    ),
    OcrLanguagePack(
        code = "fil",
        englishName = "Filipino",
        nativeName = "Filipino",
        sizeBytes = 1841715L,
        sha256 = "2b17f68014ab44b88b5e2334ebcd0ce0090d9af7c6fbef6fab22e0bbd9a934dd"
    ),
    OcrLanguagePack(
        code = "fin",
        englishName = "Finnish",
        nativeName = "Suomi",
        sizeBytes = 7865732L,
        sha256 = "61a04cd62b507c3d9ae0e1cda399e6715ebf49dea9df47897c8acdcd3bd3e13c"
    ),
    OcrLanguagePack(
        code = "fra",
        englishName = "French",
        nativeName = "Français",
        sizeBytes = 1130365L,
        sha256 = "ced037562e8c80c13122dece28dd477d399af80911a28791a66a63ac1e3445ca"
    ),
    OcrLanguagePack(
        code = "frm",
        englishName = "French, Middle (ca. 1400-1600)",
        nativeName = "Moyen français",
        sizeBytes = 2024948L,
        sha256 = "3fe6eed7108136a85dbbf53baf23d9fb435afe1262323f5fba7711b6c6048728"
    ),
    OcrLanguagePack(
        code = "glg",
        englishName = "Galician",
        nativeName = "Galego",
        sizeBytes = 2554555L,
        sha256 = "7947619c5544d86849f563bd737ad90dbea9f5319fbd838c4747a7a1cd40b260"
    ),
    OcrLanguagePack(
        code = "kat",
        englishName = "Georgian",
        nativeName = "ქართული",
        sizeBytes = 2524769L,
        sha256 = "557abb6f1c68bc1b286f1bdd00bb6b82f85a427a91899807dab6c2f6c7986731"
    ),
    OcrLanguagePack(
        code = "kat_old",
        englishName = "Georgian (Old)",
        nativeName = "ძველი ქართული",
        sizeBytes = 423167L,
        sha256 = "7b77290303d5d88db6adc5b679d1eb876e3c62f64c8999e919bcb4608af379bc"
    ),
    OcrLanguagePack(
        code = "deu",
        englishName = "German",
        nativeName = "Deutsch",
        sizeBytes = 1525436L,
        sha256 = "19d219bbb6672c869d20a9636c6816a81eb9a71796cb93ebe0cb1530e2cdb22d"
    ),
    OcrLanguagePack(
        code = "deu_latf",
        englishName = "German (Fraktur)",
        nativeName = "Deutsch (Fraktur)",
        sizeBytes = 6423052L,
        sha256 = "7cd1b541e9d3884b9546a7d292c4f349cdb45ff646b4b43166dfc5099a8ad1a1"
    ),
    OcrLanguagePack(
        code = "ell",
        englishName = "Greek",
        nativeName = "Ελληνικά",
        sizeBytes = 1419514L,
        sha256 = "4fba8a0b461038d51f1c20d043d4f2ac38c4e778f1b90830847f7bd8fa3ba726"
    ),
    OcrLanguagePack(
        code = "grc",
        englishName = "Greek, Ancient (to 1453)",
        nativeName = "Ἀρχαία ἑλληνική",
        sizeBytes = 2246328L,
        sha256 = "57b735557eeb67503803cf9f99786dd0b62417931352601952a0b1a23b6c4759"
    ),
    OcrLanguagePack(
        code = "guj",
        englishName = "Gujarati",
        nativeName = "ગુજરાતી",
        sizeBytes = 1418394L,
        sha256 = "fa69658614b4946a9afae8853d67e0689838803dfa3d12c2e35ec53ee6f8df34"
    ),
    OcrLanguagePack(
        code = "hat",
        englishName = "Haitian Creole",
        nativeName = "Kreyòl ayisyen",
        sizeBytes = 1976902L,
        sha256 = "842e489a0e0eb12c72b5cb12e9e6624aae5928de1d097d76445474c263ce8b5a"
    ),
    OcrLanguagePack(
        code = "heb",
        englishName = "Hebrew",
        nativeName = "עברית",
        sizeBytes = 961404L,
        sha256 = "11f9e43ab227f786352a50f75c94c2e9906f1baba86d93276da19da7ce0904db"
    ),
    OcrLanguagePack(
        code = "hin",
        englishName = "Hindi",
        nativeName = "हिन्दी",
        sizeBytes = 1122751L,
        sha256 = "4c73ffc59d497c186b19d1e90f5d721d678ea6b2e277b719bee4e2af12271825"
    ),
    OcrLanguagePack(
        code = "hun",
        englishName = "Hungarian",
        nativeName = "Magyar",
        sizeBytes = 5296273L,
        sha256 = "35067e7cfe102dcdc953f9a758fdfaa6296b17a1ee6d874ee780fa306430b9fb"
    ),
    OcrLanguagePack(
        code = "isl",
        englishName = "Icelandic",
        nativeName = "Íslenska",
        sizeBytes = 2278973L,
        sha256 = "5ec828c363f3f0062c3caf08216677cf5f3c0c981b05fab445123a16b98f10a9"
    ),
    OcrLanguagePack(
        code = "ind",
        englishName = "Indonesian",
        nativeName = "Bahasa Indonesia",
        sizeBytes = 1122661L,
        sha256 = "69786901da87ab8766c1ea7fbb10b28f2110c14da3f6c8f2735df131fba95d88"
    ),
    OcrLanguagePack(
        code = "iku",
        englishName = "Inuktitut",
        nativeName = "ᐃᓄᒃᑎᑐᑦ",
        sizeBytes = 2802266L,
        sha256 = "81ef16ee0fa0a3548c8a2d1ff10786e3278b6720e51cefd9a81a506f52660223"
    ),
    OcrLanguagePack(
        code = "gle",
        englishName = "Irish",
        nativeName = "Gaeilge",
        sizeBytes = 1181824L,
        sha256 = "2fe9ba6119aac7e2a20d6cfb69ed91afe9520f41bc7e3a903f84280f2663858d"
    ),
    OcrLanguagePack(
        code = "ita",
        englishName = "Italian",
        nativeName = "Italiano",
        sizeBytes = 2701314L,
        sha256 = "b8f89e1e785118dac4d51ae042c029a64edb5c3ee42ef73027a6d412748d8827"
    ),
    OcrLanguagePack(
        code = "ita_old",
        englishName = "Italian (Old)",
        nativeName = "Italiano antico",
        sizeBytes = 3286123L,
        sha256 = "ee85de25acf70d5eeefdb3012424814a18ab368183099cc2c3f2fe2d3dce3b02"
    ),
    OcrLanguagePack(
        code = "jpn",
        englishName = "Japanese",
        nativeName = "日本語",
        sizeBytes = 2471260L,
        sha256 = "1f5de9236d2e85f5fdf4b3c500f2d4926f8d9449f28f5394472d9e8d83b91b4d"
    ),
    OcrLanguagePack(
        code = "jpn_vert",
        englishName = "Japanese (Vertical)",
        nativeName = "日本語（縦書き）",
        sizeBytes = 3037480L,
        sha256 = "bf1e2640954691797e2dc14f38533e601b59ee37958698ae0f0b81dc6f09c71b"
    ),
    OcrLanguagePack(
        code = "jav",
        englishName = "Javanese",
        nativeName = "Basa Jawa",
        sizeBytes = 2982741L,
        sha256 = "46107b6bed3bf2d9617e5e192e52524e368242543fead1a7175c363dddd400f2"
    ),
    OcrLanguagePack(
        code = "kan",
        englishName = "Kannada",
        nativeName = "ಕನ್ನಡ",
        sizeBytes = 3608331L,
        sha256 = "bd31e6b6ae93271e3bcf5383d306d8eefbb91542937cd6d735a5930c970e61d8"
    ),
    OcrLanguagePack(
        code = "kaz",
        englishName = "Kazakh",
        nativeName = "Қазақ тілі",
        sizeBytes = 4734644L,
        sha256 = "fcc01eed3815a42b9c6321c4c9d3606f39b166cbf95ade98b7d8d12063eae53d"
    ),
    OcrLanguagePack(
        code = "khm",
        englishName = "Khmer",
        nativeName = "ខ្មែរ",
        sizeBytes = 1446926L,
        sha256 = "47f110575341b322052f3becbefee61a3ecf1ef549352b5d4d33d28afe30d099"
    ),
    OcrLanguagePack(
        code = "kor",
        englishName = "Korean",
        nativeName = "한국어",
        sizeBytes = 1677415L,
        sha256 = "6b85e11d9bbf07863b97b3523b1b112844c43e713df8b66418a081fd1060b3b2"
    ),
    OcrLanguagePack(
        code = "kor_vert",
        englishName = "Korean (Vertical)",
        nativeName = "한국어 (세로)",
        sizeBytes = 1113715L,
        sha256 = "c28f19dee36927baba5215fb793a3c00fff3ef2cfbcaa100122401d8f4374869"
    ),
    OcrLanguagePack(
        code = "kmr",
        englishName = "Kurmanji (Northern Kurdish)",
        nativeName = "Kurmancî",
        sizeBytes = 3568615L,
        sha256 = "a3ef2daa828399ca8d6ae69edfa21ed21aa5abb3f868e2024d3235406312e7b6"
    ),
    OcrLanguagePack(
        code = "kir",
        englishName = "Kyrgyz",
        nativeName = "Кыргызча",
        sizeBytes = 9928497L,
        sha256 = "9777956300900b528d26932cf80693f95e75143433fb851d567194bcc38a31ae"
    ),
    OcrLanguagePack(
        code = "lao",
        englishName = "Lao",
        nativeName = "ລາວ",
        sizeBytes = 6386744L,
        sha256 = "20124962e93e68121e02c49a949d1f9df5db87dd62e5e4aa578362ca532444f8"
    ),
    OcrLanguagePack(
        code = "lat",
        englishName = "Latin",
        nativeName = "Latina",
        sizeBytes = 3187463L,
        sha256 = "3859d8ba60404f4b79830622625bbc76fb4ee2808eac1ad360ffa77f0a533328"
    ),
    OcrLanguagePack(
        code = "lav",
        englishName = "Latvian",
        nativeName = "Latviešu",
        sizeBytes = 2717247L,
        sha256 = "7d9eaf22254b381f18b806cd6cb647862a397a7221adbce3e22cc421793a8847"
    ),
    OcrLanguagePack(
        code = "lit",
        englishName = "Lithuanian",
        nativeName = "Lietuvių",
        sizeBytes = 3154896L,
        sha256 = "1e383df5b055583bc01cb5764ecdf74c540753f2cb3f8205e7105361da4bc989"
    ),
    OcrLanguagePack(
        code = "ltz",
        englishName = "Luxembourgish",
        nativeName = "Lëtzebuergesch",
        sizeBytes = 2606426L,
        sha256 = "5516a78efa30c050da7eb0727fec3de59670c19735c00678a67fdad98e4b3ec1"
    ),
    OcrLanguagePack(
        code = "mkd",
        englishName = "Macedonian",
        nativeName = "Македонски",
        sizeBytes = 1600188L,
        sha256 = "58622bf154830fa62103359938564aeb8112b929759e22a48224f3ecfaac34c6"
    ),
    OcrLanguagePack(
        code = "msa",
        englishName = "Malay",
        nativeName = "Bahasa Melayu",
        sizeBytes = 1747801L,
        sha256 = "e41a3e5febfec50c90371eb1cbb17a48b10cad387900e3420b1f134c1b766cba"
    ),
    OcrLanguagePack(
        code = "mal",
        englishName = "Malayalam",
        nativeName = "മലയാളം",
        sizeBytes = 5275996L,
        sha256 = "bd05cbf1b197e7810d2903419aedb06f9ef77bfedf50b358673c1d18d707cdb4"
    ),
    OcrLanguagePack(
        code = "mlt",
        englishName = "Maltese",
        nativeName = "Malti",
        sizeBytes = 2308796L,
        sha256 = "3040b443d5d49e4183da0eaaf58d1033c3a616153d35d2342a56777f9bbb31c7"
    ),
    OcrLanguagePack(
        code = "mar",
        englishName = "Marathi",
        nativeName = "मराठी",
        sizeBytes = 2118233L,
        sha256 = "0ba3f2d116972e72fe9e176bc84c38e81dfb6670f4ed1f7f6c8e16a27da7cb61"
    ),
    OcrLanguagePack(
        code = "equ",
        englishName = "Math / Equations",
        nativeName = "Math / Equations",
        sizeBytes = 2251950L,
        sha256 = "8f660323d8a7b7a0e8d2fae1a3439e6e470222bfbb990b2ab7fe9e1fb4791c0b"
    ),
    OcrLanguagePack(
        code = "mon",
        englishName = "Mongolian",
        nativeName = "Монгол",
        sizeBytes = 2137042L,
        sha256 = "a151a3806d61ac43619cd383896d551ba5c3b07388ffec6fc83c8c604d677570"
    ),
    OcrLanguagePack(
        code = "mri",
        englishName = "Māori",
        nativeName = "Te Reo Māori",
        sizeBytes = 862973L,
        sha256 = "8552be985e8fa0210d6d815d736151d645089b590a56f2d92391fb864e8bf9c9"
    ),
    OcrLanguagePack(
        code = "nep",
        englishName = "Nepali",
        nativeName = "नेपाली",
        sizeBytes = 1002911L,
        sha256 = "280ba9450b4f21afbf5985e0de87857b75a972577c50ef0603c141ddde4f1cb8"
    ),
    OcrLanguagePack(
        code = "nor",
        englishName = "Norwegian",
        nativeName = "Norsk",
        sizeBytes = 3610079L,
        sha256 = "0451eb4f8049ae78196806bf878a389a2f40f1386fe038568cf4441226ba6ef2"
    ),
    OcrLanguagePack(
        code = "oci",
        englishName = "Occitan",
        nativeName = "Occitan",
        sizeBytes = 6322087L,
        sha256 = "747b9be4c5b80b4c730ce4f426a3b85060a1bb0de54cd566fcbdcb7f407940c9"
    ),
    OcrLanguagePack(
        code = "ori",
        englishName = "Odia",
        nativeName = "ଓଡ଼ିଆ",
        sizeBytes = 1480066L,
        sha256 = "36f3135e61d501a3acfad41f5fe60b8e791274fff4c5375c969fdcca980cdbac"
    ),
    OcrLanguagePack(
        code = "pus",
        englishName = "Pashto",
        nativeName = "پښتو",
        sizeBytes = 1772087L,
        sha256 = "f15550bfe3a20ca781cf5afb7b2af6ee769c6521cf4bb990848e72856b484600"
    ),
    OcrLanguagePack(
        code = "fas",
        englishName = "Persian",
        nativeName = "فارسی",
        sizeBytes = 431500L,
        sha256 = "db1c0a91208aff00d3cf1ed2c1d23f76419afd5f024688b4f71adc3f2ce4a505"
    ),
    OcrLanguagePack(
        code = "pol",
        englishName = "Polish",
        nativeName = "Polski",
        sizeBytes = 4765518L,
        sha256 = "c4476cdbc0e33d898d32345122b7be1cbf85ace15f920f06c7714756e1ef79b2"
    ),
    OcrLanguagePack(
        code = "por",
        englishName = "Portuguese",
        nativeName = "Português",
        sizeBytes = 1982756L,
        sha256 = "c4932b937207a9514b7514d518b931a99938c02a28a5a5a553f8599ed58b7deb"
    ),
    OcrLanguagePack(
        code = "pan",
        englishName = "Punjabi",
        nativeName = "ਪੰਜਾਬੀ",
        sizeBytes = 497721L,
        sha256 = "1ec0907fc3534065ea9ae190c6bb7ec9e5c74fd9d2fa996aaec7407f11ad8131"
    ),
    OcrLanguagePack(
        code = "que",
        englishName = "Quechua",
        nativeName = "Runasimi",
        sizeBytes = 5026336L,
        sha256 = "9a3f78b010254ae237a7ca89e65e6d0c349221e437ac1575df1877e63a76bf57"
    ),
    OcrLanguagePack(
        code = "ron",
        englishName = "Romanian",
        nativeName = "Română",
        sizeBytes = 2376323L,
        sha256 = "9adfde6b51ba4b97efd10ea37c3070fd3fc2bad7815e81f5c3c198cd96216cc9"
    ),
    OcrLanguagePack(
        code = "rus",
        englishName = "Russian",
        nativeName = "Русский",
        sizeBytes = 3861738L,
        sha256 = "e16e5e036cce1d9ec2b00063cf8b54472625b9e14d893a169e2b0dedeb4df225"
    ),
    OcrLanguagePack(
        code = "san",
        englishName = "Sanskrit",
        nativeName = "संस्कृतम्",
        sizeBytes = 12404677L,
        sha256 = "a399958921c64e7d2319369ade1e74b4db2577744ac5bfeabd16663cf743b91c"
    ),
    OcrLanguagePack(
        code = "gla",
        englishName = "Scottish Gaelic",
        nativeName = "Gàidhlig",
        sizeBytes = 3068307L,
        sha256 = "cb7b206d9f56b601d1666683ea8a516c8bb9c04362dbb874fc9665b339b72adf"
    ),
    OcrLanguagePack(
        code = "osd",
        englishName = "Script & Orientation Detection",
        nativeName = "OSD",
        sizeBytes = 10562727L,
        sha256 = "9cf5d576fcc47564f11265841e5ca839001e7e6f38ff7f7aacf46d15a96b00ff"
    ),
    OcrLanguagePack(
        code = "srp",
        englishName = "Serbian (Cyrillic)",
        nativeName = "Српски",
        sizeBytes = 2149931L,
        sha256 = "aa41ae3d9cc705e60d398ab38a5c3cc8b772c0d420c7d4f0859beb13d0e321b6"
    ),
    OcrLanguagePack(
        code = "srp_latn",
        englishName = "Serbian (Latin)",
        nativeName = "Srpski",
        sizeBytes = 3281787L,
        sha256 = "54b2e001bd8a336bdffc249c1487b8b7cb712f0a031f2551930ba050ebefa2a0"
    ),
    OcrLanguagePack(
        code = "snd",
        englishName = "Sindhi",
        nativeName = "سنڌي",
        sizeBytes = 1694035L,
        sha256 = "f25cae3b325b0a6dc4dd5d8aeb3ac40b129a18bdd92666317022ee198f7878a7"
    ),
    OcrLanguagePack(
        code = "sin",
        englishName = "Sinhala",
        nativeName = "සිංහල",
        sizeBytes = 1727413L,
        sha256 = "bc75c6df2375a30c9f7e759fa7d4b58ae3ecf9ce72668a702d01acb13e551422"
    ),
    OcrLanguagePack(
        code = "slk",
        englishName = "Slovak",
        nativeName = "Slovenčina",
        sizeBytes = 4427661L,
        sha256 = "fbcc400a9c74c6a13d922fcb1211b655d1b165387b675ed75cd2dbd756b974a5"
    ),
    OcrLanguagePack(
        code = "slv",
        englishName = "Slovenian",
        nativeName = "Slovenščina",
        sizeBytes = 3003829L,
        sha256 = "b937632c17ce5fdf20535d25feec044da10a0c4c8234f4302d5606fd671cf60d"
    ),
    OcrLanguagePack(
        code = "spa",
        englishName = "Spanish",
        nativeName = "Español",
        sizeBytes = 2294433L,
        sha256 = "6f2e04d02774a18f01bed44b1111f2cd7f3ba7ac9dc4373cd3f898a40ea6b464"
    ),
    OcrLanguagePack(
        code = "spa_old",
        englishName = "Spanish (Old)",
        nativeName = "Español antiguo",
        sizeBytes = 2894755L,
        sha256 = "11d89a6763ff134ef8f7e41b995974d36fba5d1a807156d3202d7bf991bb1823"
    ),
    OcrLanguagePack(
        code = "sun",
        englishName = "Sundanese",
        nativeName = "Basa Sunda",
        sizeBytes = 1369500L,
        sha256 = "fa939213b005b3477a1032b7222f63cd0b0ac486f83fd9554caf653d6e6c6ffe"
    ),
    OcrLanguagePack(
        code = "swa",
        englishName = "Swahili",
        nativeName = "Kiswahili",
        sizeBytes = 2167651L,
        sha256 = "395439d1ec308535066cbaea9b15e0e4cc81f8609170af76ab7e7e8d3ec42f3e"
    ),
    OcrLanguagePack(
        code = "swe",
        englishName = "Swedish",
        nativeName = "Svenska",
        sizeBytes = 4167034L,
        sha256 = "f7304988d41f833efebcc2d529df54b1903ecebbc3da1faabd19a0fddd4fe586"
    ),
    OcrLanguagePack(
        code = "syr",
        englishName = "Syriac",
        nativeName = "ܣܘܪܝܝܐ",
        sizeBytes = 2207208L,
        sha256 = "7435b43466da8343619bdc43c4da8dc8581f21aab3337fa1bd22ed8a8c10af04"
    ),
    OcrLanguagePack(
        code = "tgk",
        englishName = "Tajik",
        nativeName = "Тоҷикӣ",
        sizeBytes = 2602685L,
        sha256 = "7b32ed1374649b9b44b9a20ed07f1e86c1e1004c3bd11ce182496a47a18cb321"
    ),
    OcrLanguagePack(
        code = "tat",
        englishName = "Tatar",
        nativeName = "Татарча",
        sizeBytes = 1072896L,
        sha256 = "7ad946d753f4b9688e4e4bcf525a931f486da4aaa9020e32b6a7262718bdf093"
    ),
    OcrLanguagePack(
        code = "tel",
        englishName = "Telugu",
        nativeName = "తెలుగు",
        sizeBytes = 2769654L,
        sha256 = "d10691fddd5b67802e1c12800ebb321d3b8bcd8d24a2ac3ff206f93188c04ab5"
    ),
    OcrLanguagePack(
        code = "tha",
        englishName = "Thai",
        nativeName = "ไทย",
        sizeBytes = 1072600L,
        sha256 = "294227cc2d1292b0acb28d61d4115c88252b96d466ca90b417cf4cf0c67bf07c"
    ),
    OcrLanguagePack(
        code = "bod",
        englishName = "Tibetan",
        nativeName = "བོད་ཡིག",
        sizeBytes = 1966440L,
        sha256 = "1aab1db8dae337dfc8fa0f94a1c137c47e4c7857c3e6b30093ec726cef912a0b"
    ),
    OcrLanguagePack(
        code = "tir",
        englishName = "Tigrinya",
        nativeName = "ትግርኛ",
        sizeBytes = 378822L,
        sha256 = "73d7430c22a062b061f603a2c1d70c4ea4aa092f7a932a97921926e15b4fdb3d"
    ),
    OcrLanguagePack(
        code = "ton",
        englishName = "Tongan",
        nativeName = "Lea fakatonga",
        sizeBytes = 947249L,
        sha256 = "23d36448a3c59499da59502419ffcaa279056fa369a0fa2c798e066321d01bd1"
    ),
    OcrLanguagePack(
        code = "tur",
        englishName = "Turkish",
        nativeName = "Türkçe",
        sizeBytes = 4550554L,
        sha256 = "7393381111e1152420fc4092cb44eef4237580d21b92bf30d7d221aad192c6b7"
    ),
    OcrLanguagePack(
        code = "ukr",
        englishName = "Ukrainian",
        nativeName = "Українська",
        sizeBytes = 3825102L,
        sha256 = "d59e53e2bded32f4445f124b4b00240fcac7e8044c003ab822ccb94f0b3db59b"
    ),
    OcrLanguagePack(
        code = "urd",
        englishName = "Urdu",
        nativeName = "اردو",
        sizeBytes = 1398718L,
        sha256 = "62e8250ce2a994106e313a82e26a516a39e2cf159d0ce3c5b5008387fd0d555f"
    ),
    OcrLanguagePack(
        code = "uig",
        englishName = "Uyghur",
        nativeName = "ئۇيغۇرچە",
        sizeBytes = 2794272L,
        sha256 = "163b360268c39fc69e0c0dc9299c06dfe7a6c51ef8f33766da75022217b69b22"
    ),
    OcrLanguagePack(
        code = "uzb_cyrl",
        englishName = "Uzbek (Cyrillic)",
        nativeName = "Ўзбек",
        sizeBytes = 1563501L,
        sha256 = "a2fe0b3f0eb4a5e46252470160ad51cc5f3c4c0f390ba67d1911beb0dbe80cc8"
    ),
    OcrLanguagePack(
        code = "uzb",
        englishName = "Uzbek (Latin)",
        nativeName = "Oʻzbek",
        sizeBytes = 6470703L,
        sha256 = "0e39021eefe692906b50d9bd22e580fa57fe43fa35db6846ad8b6369ddc21ea8"
    ),
    OcrLanguagePack(
        code = "vie",
        englishName = "Vietnamese",
        nativeName = "Tiếng Việt",
        sizeBytes = 531275L,
        sha256 = "79df64caf7bcfb2a27df5042ecb6121e196eada34da774956995747636d5bfa1"
    ),
    OcrLanguagePack(
        code = "cym",
        englishName = "Welsh",
        nativeName = "Cymraeg",
        sizeBytes = 2208919L,
        sha256 = "7f6ee3374749645a7c92dfe773f5c3d6492194d371712ecfd775edc53c363fb4"
    ),
    OcrLanguagePack(
        code = "fry",
        englishName = "Western Frisian",
        nativeName = "Frysk",
        sizeBytes = 1906018L,
        sha256 = "7c9dbc47ef3848e33b623d1b927dd4d998ed39ff750fbc0f14aeb0f627b5da15"
    ),
    OcrLanguagePack(
        code = "yid",
        englishName = "Yiddish",
        nativeName = "ייִדיש",
        sizeBytes = 545606L,
        sha256 = "f9a3d74076460a505dc0c6b59a0f5bd1108c6436d570954223b3695988d1666d"
    ),
    OcrLanguagePack(
        code = "yor",
        englishName = "Yoruba",
        nativeName = "Yorùbá",
        sizeBytes = 963400L,
        sha256 = "17ab3855f1ba9056183759a84e4c11cebf417a7d3c8c2cdcc37537d7fbffba3d"
    )
)
