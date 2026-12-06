package com.tibatech.gptmax.core.science

/**
 * Chemistry rules catalog — atomic structure, periodic trends, bonding,
 * stoichiometry, solutions, gases, thermochemistry, kinetics, equilibrium,
 * acids & bases, electrochemistry, nuclear, organic chemistry.
 */
object ChemistryReference {

    object Constants {
        const val NA = 6.02214076e23
        const val RGAS = 8.314462618           // J/mol·K
        const val RGAS_L = 0.082057366080960   // L·atm/(mol·K)
        const val FARADAY = 96485.33212        // C/mol
        const val STP_MOLAR_VOLUME = 22.4      // لتر/مول عند STP (0°C، 1 atm)
        const val KW = 1.0e-14                 // ثابت التأين للماء عند 25°C
    }

    val RULES: List<ScienceRule> = listOf(
        // ============================================================ البنية الذرية والمولات
        ScienceRule(
            id = "chem.stoich.mole",
            domain = ScienceDomain.CHEMISTRY, topic = "المولات",
            title = "المول وعدد أفوجادرو",
            formula = "n = m ÷ M؛ عدد الجسيمات = n × N_A حيث N_A = 6.022×10²³؛ الحجم عند STP: V = n × 22.4 لتر",
            statement = "الجسر الكمي بين الكتلة وعدد الجسيمات والحجم الغازي.",
            variables = "n عدد المولات، m الكتلة بالجرام، M الكتلة المولية g/mol (مجموع الأوزان الذرية).",
            conditions = "22.4 لتر/مول صالح للغازات عند STP فقط (0°C و1 atm).",
            triggers = listOf("مول", "افوجادرو", "عدد المولات", "كتلة مولية", "mole", "avogadro", "molar mass"),
        ),
        ScienceRule(
            id = "chem.stoich.oxidation-numbers",
            domain = ScienceDomain.CHEMISTRY, topic = "الستوكيومترية",
            title = "قواعد أرقام الأكسدة (ثمان قواعد)",
            formula = "الذرّة الحرة = 0؛ أيون أحادي = شحنته؛ الأكسجين عادة −2؛ الهيدروجين +1 (مع الفلزات −1)؛ الفلور −1 دائمًا؛ الجمع لجزيء متعادل = 0 ولأيون = شحنة الأيون",
            statement = "القواعد الثمان لتحديد أرقام الأكسدة بالترتيب — الفلور أولًا ثم الأكسجين ثم الباقي.",
            variables = "مجموعها يعطي الشحنة الكلية.",
            conditions = "البيروكسيدات: أكسجين −1؛ الهيدرِدات: هيدروجين −1؛ أرقام الأكسدة ليست شحنات حقيقية دائمًا.",
            triggers = listOf("رقم الاكسدة", "حالة الاكسدة", "oxidation number", "oxidation state", "القواعد الثمان"),
        ),
        ScienceRule(
            id = "chem.stoich.redox",
            domain = ScienceDomain.CHEMISTRY, topic = "الستوكيومترية",
            title = "الأكسدة والاختزال وموازنتها",
            formula = "أكسدة = فقد إلكترونات (يرتفع رقم الأكسدة)؛ اختزال = اكتساب إلكترونات (ينخفض)؛ الموازنة: اكتب نصف التفاعلين، وازن O بالماء وH بـ H⁺ ثم وازن الشحنات بالإلكترونات واجمعهما",
            statement = "كل تفاعل أكسدة-اختزال ينقل إلكترونات؛ أعدادها المتقابلة تحدد النسب.",
            variables = "العامل المؤكسد يختزل نفسه والعكس.",
            conditions = "في الوسط القاعدي أضف OH⁻ لموازنة H⁺ ثم اجمع إلى ماء.",
            triggers = listOf("اكسدة اختزال", "موازنة الاكسدة", "نصف التفاعل", "redox", "oxidation reduction", "الالكترونات المنقولة"),
        ),
        ScienceRule(
            id = "chem.stoich.limiting-yield",
            domain = ScienceDomain.CHEMISTRY, topic = "الستوكيومترية",
            title = "المتفاعل المحدد والناتج الفعلي",
            formula = "حساب مولات كل متفاعل ÷ معامله في المعادلة؛ الأصغر هو المحدد؛ النسبة المئوية للناتج = (الفعلي ÷ النظري) × 100%",
            statement = "التفاعل يتوقف عند نفاد المتفاعل المحدد؛ الناتج الفعلي أقل من النظري دائمًا.",
            variables = "قارن بالمولات لا بالكتل — الخطأ الأشيع.",
            conditions = "الناتج الفعلي لا يمكن أن يتجاوز 100%؛ تجاوزها يعني ناتجًا غير نقي أو خطأ قياس.",
            triggers = listOf("المتفاعل المحدد", "الناتج النظري", "النسبة المئوية للناتج", "limiting reagent", "percent yield", "الناتج الفعلي"),
        ),

        // ============================================================ الجدول الدوري والروابط
        ScienceRule(
            id = "chem.periodic.trends",
            domain = ScienceDomain.CHEMISTRY, topic = "الجدول الدوري",
            title = "النزعات الدورية",
            formula = "نصف القطر: يزيد نزولًا في المجموعة ويقل يمينًا في الدورة؛ طاقة التأين والكهروسلبية: تعكس ذلك تمامًا؛ الرسوخ المعدني: يزيد نزولًا ويسارًا",
            statement = "اتجاهات الحجم والتأين والكهروسلبية والطابع المعدني في الجدول.",
            variables = "الفلور أعلى كهروسلبية (4.0)؛ السيزيوم أدناها.",
            conditions = "الشذوذات: بيريليوم وبورون، نيتروجين وأكسجين بسبب امتلاء/تنصيف المدارات.",
            triggers = listOf("نزعات دورية", "نصف القطر", "طاقة التأين", "الكهروسلبية", "periodic trends", "electronegativity", "ionization"),
        ),
        ScienceRule(
            id = "chem.bonding.types",
            domain = ScienceDomain.CHEMISTRY, topic = "الروابط",
            title = "أنواع الروابط ومعيار الفرق",
            formula = "فرق الكهروسلبية: < 0.4 تساهمي غير قطبي؛ 0.4 – 1.7 تساهمي قطبي؛ > 1.7 أيوني (تقريبي)",
            statement = "تصنيف الرابطة حسب فرق الكهروسلبية بين الذرتين.",
            variables = "الأيوني ينقل إلكترونات والتساهمي يتشارك.",
            conditions = "الحدود تقريبية؛ الرابطة سلسلة متدرجة لا قفزة؛ أيوني كلاسيكي: فلز + لافلز.",
            triggers = listOf("روابط", "رابطة ايونية", "تساهمية", "قطبية", "ionic bond", "covalent", "polar", "كهروسلبية فرق"),
        ),
        ScienceRule(
            id = "chem.bonding.vsepr",
            domain = ScienceDomain.CHEMISTRY, topic = "الروابط",
            title = "جدول VSEPR للأشكال الجزيئية",
            formula = "2 مجالات خطي (180°)؛ 3 مثلثي مستوي (120°)؛ 4 رباعي السطوح (109.5°)؛ 5 ثنائي الهرم (90°/120°)؛ 6 ثماني السطوح (90°)؛ الزوج غير الرابط يضغط الزوايا أقل",
            statement = "شكل الجزيء يتبع تنافر مجالات الإلكترون حول الذرة المركزية.",
            variables = "المجال = رابطة (أحادية/ثنائية/ثلاثية مجتمعة) + زوج غير رابط.",
            conditions = "مثال: ماء 2 روابط + 2 أزواج ⇒ منحنٍ (104.5°)؛ أمونيا ⇒ هرم ثلاثي (107°).",
            triggers = listOf("vsepr", "الشكل الجزيئي", "رباعي السطوح", "زوايا الرابطة", "molecular geometry", "زوج غير رابط"),
        ),
        ScienceRule(
            id = "chem.bonding.hybridization",
            domain = ScienceDomain.CHEMISTRY, topic = "الروابط",
            title = "جدول الهجين الذري",
            formula = "sp: خطي (2 مجالات، رابطة ثلاثية)؛ sp²: مثلثي (3 مجالات، رابطة ثنائية)؛ sp³: رباعي (4 مجالات، روابط أحادية)",
            statement = "نوع الهجين يتبع عدد مجالات الإلكترون حول الذرة المركزية.",
            variables = "يمتد أيضًا إلى sp³d (5) وsp³d² (6).",
            conditions = "الكربون في الألكانات sp³ والألكينات sp² والألكاينات sp.",
            triggers = listOf("هجين", "الهجينة", "hybridization", "sp3", "sp2", "sp"),
        ),
        ScienceRule(
            id = "chem.bonding.imf",
            domain = ScienceDomain.CHEMISTRY, topic = "الروابط",
            title = "قوى التجاذب بين الجزيئات",
            formula = "الترتيب العام بالقوة: الرابطة الهيدروجينية > ثنائي القطب الدائم > لندن (التشتت)؛ اللندن يزيد مع الحجم الكلي والالتصاق السطحي",
            statement = "القوى التي تحدد درجات الغليان والذوبانية — بين الجزيئات لا داخلها.",
            variables = "الرابطة الهيدروجينية تشترط H موصولًا بـ N أو O أو F.",
            conditions = "الشذوذ الشهير: ماء يغلي 100°C مقابل H₂S −60°C بسبب الروابط الهيدروجينية.",
            triggers = listOf("قوى التجاذب", "الرابطة الهيدروجينية", "لندن", "intermolecular", "hydrogen bond", "vanderwaals"),
        ),

        // ============================================================ المحاليل
        ScienceRule(
            id = "chem.solutions.molarity-dilution",
            domain = ScienceDomain.CHEMISTRY, topic = "المحاليل",
            title = "المولارية والتخفيف",
            formula = "M = n ÷ V(لتر) = (الكتلة ÷ M_المولية) ÷ V؛ التخفيف: M₁V₁ = M₂V₂",
            statement = "تركيز المحلول بالمولارية وقانون التخفيف.",
            variables = "V باللتر دائمًا في المولارية.",
            conditions = "التخفيف يغير التركيز لا عدد المولات.",
            triggers = listOf("مولارية", "تركيز", "تخفيف", "molarity", "concentration", "dilution", "m1v1"),
        ),
        ScienceRule(
            id = "chem.solutions.other-concentrations",
            domain = ScienceDomain.CHEMISTRY, topic = "المحاليل",
            title = "تركيزات أخرى",
            formula = "النسبة الكتلية % = (كتلة المذاب ÷ كتلة المحلول) × 100؛ الجزء المولي: x = n_المذاب ÷ Σn؛ الmolality m = n ÷ كتلة المذيب (كجم)؛ ppm = (الكتلة المذاب ÷ الكل) × 10⁶",
            statement = "بقية وحدات التركيز الأربع الشائعة.",
            variables = "الmolality لا تتغير مع الحرارة (كتلة لا حجم) — ميزتها على المولارية.",
            conditions = "ppm للتراكيز الصغيرة جدًا في الماء ≈ mg/L.",
            triggers = listOf("نسبة كتلية", "جزء مولي", "مولاليتي", "ppm", "mole fraction", "molality", "mass percent"),
        ),
        ScienceRule(
            id = "chem.solutions.solubility-rules",
            domain = ScienceDomain.CHEMISTRY, topic = "المحاليل",
            title = "قواعد الذوبانية الأساسية",
            formula = "ذائبة دائمًا: أملاح النيترات والأسيتات وأملاح الفلزات القلوية والأمونيوم؛ غير ذائبة غالبًا: الكربونات والفوسفات والسلفيدات والهيدروكسيدات (إلا مع الفلزات القلوية)؛ الكلوريدات ذائبة إلا Ag⁺ Pb²⁺ Hg₂²⁺؛ السلفات ذائبة إلا Ba²⁺ Pb²⁺ Ca²⁺ (جزئيًا)",
            statement = "الجدول الاسترشادي للتنبؤ بتكوين الراسب في تفاعلات التبادل.",
            variables = "الاستثناءات مذكورة داخل كل مجموعة.",
            conditions = "تُستخدم للتنبؤ بالتفاعلات المزدوجة التي تنتج راسبًا أو ماءً أو غازًا.",
            triggers = listOf("قواعد الذوبانية", "الراسب", "ترسيب", "solubility rules", "precipitate", "غير ذائب"),
        ),
        ScienceRule(
            id = "chem.solutions.colligative",
            domain = ScienceDomain.CHEMISTRY, topic = "المحاليل",
            title = "الخواص الجمعية",
            formula = "رفع الغليان: ΔT_b = K_b × m؛ هبوط التجمد: ΔT_f = K_f × m؛ الضغط الأسموزي: π = M R T (i × العامل حيث i عدد الجسيمات المفتتة)",
            statement = "خواص تعتمد على عدد جسيمات المذاب لا نوعها.",
            variables = "K_b وK_f ثوابت المذيب (ماء: K_b = 0.512، K_f = 1.86 °C·kg/mol)؛ m المولالية.",
            conditions = "عامل الاختلال i: 1 للجزيئات، 2 لملح NaCl، 3 لـ CaCl₂؛ يسري في المعادلات مضروبًا.",
            triggers = listOf("خواص جمعية", "ارتفاع الغليان", "هبوط التجمد", "اسموزي", "colligative", "osmotic", "freezing point"),
        ),

        // ============================================================ الغازات
        ScienceRule(
            id = "chem.gas.laws",
            domain = ScienceDomain.CHEMISTRY, topic = "الغازات",
            title = "غاز مثالي وضغط جزئي",
            formula = "PV = nRT (R = 0.0821 L·atm/mol·K)؛ دالتون: P_الكل = ΣP_الجزئي؛ P_i = x_i × P_الكل؛ غراهم لمعدل الانتشار: (معدل 1) ÷ (معدل 2) = √(M₂ ÷ M₁)",
            statement = "معادلة الغاز المثالي بالوحدات الكيميائية، والضغط الجزيئي، والانتشار.",
            variables = "V باللتر، T بالكلفن، n بالمولات.",
            conditions = "الغازات الحقيقية تنحرف عند الضغط العالي والحرارة المنخفضة (تفاعلات الجذب بين الجزيئات).",
            triggers = listOf("قانون الغاز", "ضغط جزئي", "دالتون", "غرام انتشار", "ideal gas", "dalton", "graham", "effusion"),
        ),

        // ============================================================ الحرارة الكيميائية
        ScienceRule(
            id = "chem.thermo.hess-bond",
            domain = ScienceDomain.CHEMISTRY, topic = "الحرارة الكيميائية",
            title = "هس وحرارة الرابطة",
            formula = "هس: ΔH = ΣΔH_نواتج − ΣΔH_متفاعلات؛ بالروابط: ΔH = Σ روابط مفككة − Σ روابط مكوّنة",
            statement = "حساب حرارة التفاعل من حرارة التكوين القياسية أو من طاقات الروابط.",
            variables = "ΔH سالبة = طارد للحرارة، موجبة = ساذج للحرارة.",
            conditions = "هس مستقلة عن المسار؛ الجمع الخطي للمعادلات يسمح بقسمة وضرب وقلب المعادلات مع قلب إشارة ΔH.",
            triggers = listOf("هس", "حرارة التكوين", "حرارة الرابطة", "hess", "enthalpy", "دلتا ايتش", "طارد"),
        ),
        ScienceRule(
            id = "chem.thermo.gibbs",
            domain = ScienceDomain.CHEMISTRY, topic = "الحرارة الكيميائية",
            title = "الطاقة الحرة لجيبس",
            formula = "ΔG = ΔH − T ΔS؛ ΔG < 0 تلقائية؛ ΔG > 0 غير تلقائية؛ ΔG = 0 اتزان",
            statement = "حكم التلقائية يجمع الحرارة والانتروبيا معًا.",
            variables = "T بالكلفن؛ ΔS بالـ J/mol·K وΔH بالـ kJ/mol — وحد الوحدات قبل الجمع.",
            conditions = "عند ΔH>0 وΔS>0 التفاعلية تتلقى فقط عند الحرارة العالية؛ والعكس عند المنخفضة.",
            triggers = listOf("جيبس", "الطاقة الحرة", "تلقائية", "gibbs", "free energy", "spontaneous"),
        ),

        // ============================================================ الحركية
        ScienceRule(
            id = "chem.kinetics.rate-law",
            domain = ScienceDomain.CHEMISTRY, topic = "الحركية",
            title = "قانون المعدل والرتب",
            formula = "المعدل = k [A]^m [B]^n؛ الرتب من التجربة لا من المعادلة الموزونة؛ المجموع m+n هو رتبة التفاعل",
            statement = "حساب الرتب من مقارنة التجارب (تغيير تركيز واحد مع ثبات الباقي).",
            variables = "k ثابت المعدل يعتمد على الحرارة فقط.",
            conditions = "الرتبة 0: معدل ثابت؛ الرتبة 1: يتضاعف المعدل بتضاعف التركيز؛ الرتبة 2: يتضاعف 4 مرات.",
            triggers = listOf("قانون المعدل", "رتبة التفاعل", "rate law", "reaction order", "رتبة"),
        ),
        ScienceRule(
            id = "chem.kinetics.arrhenius-halflife",
            domain = ScienceDomain.CHEMISTRY, topic = "الحركية",
            title = "أرهينيوس ونصف العمر والرتب المتكاملة",
            formula = "k = A e^(−Ea ÷ RT)؛ الرتبة 1: ln[A] = ln[A₀] − kt و t½ = ln2 ÷ k (مستقل عن التركيز)؛ الرتبة 2: 1÷[A] = 1÷[A₀] + kt",
            statement = "أثر الحرارة على الثابت والمعادلات المتكاملة للرتب 1 و2.",
            variables = "Ea طاقة التنشيط، A العامل السابق، R = 8.314.",
            conditions = "تضاعف درجة الحرارة من 20 إلى 30°C يضاعف المعدل تقريبًا مرتين في التفاعلات الشائعة؛ المحفز يخفض Ea دون أن يُستهلك.",
            triggers = listOf("ارهينيوس", "طاقة التنشيط", "نصف العمر", "المحفز", "arrhenius", "activation energy", "catalyst", "half life chemistry"),
        ),

        // ============================================================ الاتزان
        ScienceRule(
            id = "chem.equilibrium.kc-lechatelier",
            domain = ScienceDomain.CHEMISTRY, topic = "الاتزان",
            title = "ثابت الاتزان ولو شاتليه",
            formula = "K_c = [النواتج]^معاملات ÷ [المتفاعلات]^معاملات (الغازات والمحاليل فقط، لا الصلبة ولا السائلة النقية)؛ K_p = K_c (RT)^Δn؛ لو شاتليه: النظام يقاوم التغيير",
            statement = "كتابة ثابت الاتزان وتنبؤ اتجاه الإزاحة عند التغيير.",
            variables = "Δn فرق مولات الغاز بين الطرفين.",
            conditions = "رفع الحرارة يزحزح الاتزان نحو الماصّ للحرارة؛ رفع الضغط نحو أقل عدد مولات غازية؛ المحفز لا يغير الاتزان.",
            triggers = listOf("اتزان", "kc", "kp", "لو شاتليه", "equilibrium", "le chatelier", "ازحزح"),
        ),

        // ============================================================ الحموض والقواعد
        ScienceRule(
            id = "chem.acidbase.ph",
            domain = ScienceDomain.CHEMISTRY, topic = "الحموض والقواعد",
            title = "pH و pOH والماء",
            formula = "pH = −log[H⁺]؛ pOH = −log[OH⁻]؛ pH + pOH = 14 (25°C)؛ [H⁺][OH⁻] = 1×10⁻¹⁴",
            statement = "حساب الأس الهيدروجيني وعلاقته بالهيدروكسيل.",
            variables = "pH < 7 حمضي، = 7 متعادل، > 7 قاعدي (عند 25°C).",
            conditions = "التحويل العكسي: [H⁺] = 10^(−pH)؛ كل وحدة pH تعني عشرة أضعاف.",
            triggers = listOf("ph", "poh", "اس هيدروجيني", "الاس الهيدروجيني", "حامضي قاعدي", "ph scale"),
        ),
        ScienceRule(
            id = "chem.acidbase.ka-kb",
            domain = ScienceDomain.CHEMISTRY, topic = "الحموض والقواعد",
            title = "Ka و Kb والأزواج المرافقة",
            formula = "Ka = [H⁺][A⁻] ÷ [HA]؛ Kb = [BH⁺][OH⁻] ÷ [B]؛ Ka × Kb = Kw = 10⁻¹⁴؛ pKa + pKb = 14",
            statement = "ثوابت التفكك للحمض وقاعدته المرافقة — أحدهما كبيرًا يعني الآخر صغيرًا.",
            variables = "كلما كبر Ka كان الحمض أقوى؛ الحمض القوي يفكك كاملًا (HCl, HNO₃, H₂SO₄, HBr, HI, HClO₄).",
            conditions = "القواعد القوية: هيدروكسيدات الفلزات القلوية والقلوية الترابية.",
            triggers = listOf("ka", "kb", "حمض قوي", "حمض ضعيف", "مرافق", "dissociation constant", "strong acid", "conjugate"),
        ),
        ScienceRule(
            id = "chem.acidbase.henderson-titration",
            domain = ScienceDomain.CHEMISTRY, topic = "الحموض والقواعد",
            title = "المحاليل المنظمة والتكافؤ",
            formula = "هندرسون: pH = pKa + log([قاعدة] ÷ [حمض])؛ عند نقطة التكافؤ: عدد مولات الحمض = عدد مولات القاعدة (n = M × V)؛ الحمض الضعيف عند التكافؤ: pH > 7",
            statement = "المحلول المنظم يقاوم تغير pH، ونقطة التكافؤ في المعايرة.",
            variables = "المنظم = حمض ضعيف + قاعدته المرافقة (أو عكس).",
            conditions = "أفضل منظومة عند pH ≈ pKa؛ الحمض القوي مع قاعدة قوية يعطي pH = 7 عند التكافؤ.",
            triggers = listOf("منظم", "معايرة", "نقطة التكافؤ", "هندرسون", "buffer", "titration", "equivalence point"),
        ),

        // ============================================================ الكهروكيمياء
        ScienceRule(
            id = "chem.electro.cell-potential",
            domain = ScienceDomain.CHEMISTRY, topic = "الكهروكيمياء",
            title = "خلايا الجلفان وجهد الخلية",
            formula = "E°_خلية = E°_اختزال(الكاثود) − E°_اختزال(الأنود)؛ E° > 0: تفاعل تلقائي؛ الأنود أكسدة والكاثود اختزال في الخليتين",
            statement = "حساب جهد الخلية من جهود الاختزال القياسية وتحديد الأقطاب.",
            variables = "الجدول القياسي يرتّب المواد من أقوى المؤكسدات لأضعفها.",
            conditions = "الخلية تتوقف عند E = 0 (نضوب)؛ البطارية الجافة مبدأها نفسه.",
            triggers = listOf("جهد الخلية", "جلفان", "انود كاثود", "galvanic", "cell potential", "anode cathode", "بطارية"),
        ),
        ScienceRule(
            id = "chem.electro.nernst-faraday",
            domain = ScienceDomain.CHEMISTRY, topic = "الكهروكيمياء",
            title = "نرنست وقوانين فاراداي",
            formula = "نرنست: E = E° − (0.0592 ÷ n) log Q عند 25°C؛ فاراداي: الكتلة المترسبة m = (Q × M) ÷ (n × F) حيث Q = I × t وF = 96485 C/mol",
            statement = "الجهد تحت ظروف غير قياسية والتحليل الكهربائي الكمي.",
            variables = "n عدد الإلكترونات المنقولة في التفاعل الكلي.",
            conditions = "0.0592 صالح فقط عند 25°C؛ Q > 1 يخفض الجهد عن القياسي.",
            triggers = listOf("نرنست", "فاراداي", "تحليل كهربائي", "ترسيب كهربائي", "nernst", "faraday laws", "electrolysis"),
        ),

        // ============================================================ النووية
        ScienceRule(
            id = "chem.nuclear.reactions",
            domain = ScienceDomain.CHEMISTRY, topic = "النووية",
            title = "التحولات النووية",
            formula = "ألفا: A−4 وZ−2 (نواة هيليوم)؛ بيتا −: Z+1 (نيوترون ← بروتون + إلكترون)؛ بيتا +: Z−1 (بروتون ← نيوترون + بوزيترون)؛ جاما: بلا تغيير في A أو Z؛ الموازنة: مجموع A ومجموع Z ثابتان طرفًا بطرف",
            statement = "أنواع التحلل الإشعاعي وموازنة المعادلات النووية.",
            variables = "النصف العمر: N = N₀ (1÷2)^(t ÷ t½).",
            conditions = "النواة المستقرة تحت النطاق تلتقط إلكترونًا (Z−1)؛ الكتلة النووية المفقودة تظهر كطاقة E = Δm c².",
            triggers = listOf("تحلل نووي", "الفا", "بيتا", "نصف عمر نووي", "nuclear decay", "isotope", "نظائر"),
        ),

        // ============================================================ الكيمياء العضوية
        ScienceRule(
            id = "chem.organic.functional-groups",
            domain = ScienceDomain.CHEMISTRY, topic = "العضوية",
            title = "جدول المجموعات الوظيفية",
            formula = "ألكان C−C (n/ane)؛ ألكين C=C (ـين)؛ ألكاين C≡C (ـاين)؛ كحول −OH (ـول)؛ إيثر C−O−C؛ ألدهيد −CHO (طرفي)؛ كيتون C=O (داخلي)؛ حمض كربوكسيلي −COOH؛ إستر −COO−؛ أميد −CONH₂؛ أمين −NH₂",
            statement = "المجموعات الوظيفية العشر الشائعة وأولوية تسميتها في السلسلة.",
            variables = "أولوية التسمية: حمض > إستر > أميد > ألدهيد > كيتون > كحول > أمين.",
            conditions = "المجموعة تتحكم في الخواص الكيميائية والفيزيائية للجزيء كله.",
            triggers = listOf("مجموعات وظيفية", "كحول", "الدهيد", "كيتون", "استر", "امين", "functional group", "aldehyde", "ester"),
        ),
        ScienceRule(
            id = "chem.organic.iupac-naming",
            domain = ScienceDomain.CHEMISTRY, topic = "العضوية",
            title = "قواعد التسمية IUPAC الأساسية",
            formula = "1) أطول سلسلة كربونية تحمل المجموعة الرئيسية؛ 2) ترقيم من الطرف الأقرب للمجموعة؛ 3) البادئة: الميتيل/إيتيل…؛ الجذع: ميثان/إيثان/بروبان/بيوتان… (4 = بيوتان)؛ 5 = بنتان، 6 = هكسان",
            statement = "خطة التسمية المنهجية لأي مركب عضوي بسيط.",
            variables = "الفواصل دي، والتُّري، والتِترا… للعدد المتكرر.",
            conditions = "الأرقام تفصل بين مواضع التفرعات؛ الأبجدية تثبت الترتيب عند التعادل.",
            triggers = listOf("تسمية", "iupac", "naming", "اسم المركب", "السلسلة الطويلة"),
        ),
        ScienceRule(
            id = "chem.organic.markovnikov",
            domain = ScienceDomain.CHEMISTRY, topic = "العضوية",
            title = "قاعدة ماركوفنيكوف",
            formula = "في إضافة HX إلى ألكين غير متناظر: الذرة السالبة (X) تلتصق بالكربون الأقل هيدروجينًا (الأكثر استبدالًا)",
            statement = "اتجاه الإضافة للكربون الأكثر استقرارًا للأيون الوسيط (أفضل الكربونيوم الأكثر استبدالًا).",
            variables = "الحاكم = الاستقرار النسبي للكربونيوم الوسيط (ثالثي > ثنائي > أحادي).",
            conditions = "الشرط المخالف (peroxide effect) يظهر مع HBr فقط في وجود بيروكسيدات (أنتي-ماركوفنيكوف).",
            triggers = listOf("ماركوفنيكوف", "اضافة", "alkene addition", "markovnikov", "كربونيوم"),
        ),
        ScienceRule(
            id = "chem.organic.reactions-map",
            domain = ScienceDomain.CHEMISTRY, topic = "العضوية",
            title = "خريطة تفاعلات الأكسدة والإستر",
            formula = "الكحول الأولي → أكسدة → ألدهيد → أكسدة أكمل → حمض؛ الكحول الثانوي → كيتون ويتوقف؛ الثالثي لا يتأكسد؛ الإستر: حمض + كحول ⇌ إستر + ماء (تكثيف)",
            statement = "مسارات الأكسدة المتدرجة للكحولات وتفاعل التكثيف الإسترية.",
            variables = "عامل الأكسدة الشائع: KMnO₄ أو K₂Cr₂O₇ في وسط حمضي.",
            conditions = "الإستر قابل للتحلل المائي بالعكس نفسه (saponification مع القاعدة ينتج صابونًا).",
            triggers = listOf("اكسدة الكحول", "استرة", "تكثيف", "الصابون", "esterification", "oxidation alcohol", "saponification"),
        ),
        ScienceRule(
            id = "chem.organic.isomers",
            domain = ScienceDomain.CHEMISTRY, topic = "العضوية",
            title = "أنواع الايزومرية",
            formula = "بنيوية (اختلاف ترتيب الذرات)؛ فراغية: هندسية cis/trans (تتطلب رابطة مزدوجة أو حلقة + اختلاف المستبدلات)؛ بصرية enantiomers (كربون لا متناظر بأربع مجموعات مختلفة)",
            statement = "المركبات نفسها الصيغة مختلفة التركيب — والفرق الفعلي بين الأنواع.",
            variables = "النشاط البصري يظهر مع المركب اللامتقابل chiral.",
            conditions = "الممزج البصري racemic mixture لا يدير المستوي الضوئي (انعدام صافي).",
            triggers = listOf("ايزومر", "cis trans", "بصري", "isomer", "stereoisomer", "لامتناظر"),
        ),
    )
}
