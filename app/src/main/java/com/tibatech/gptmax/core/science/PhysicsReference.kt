package com.tibatech.gptmax.core.science

/**
 * Physics rules catalog — kinematics, dynamics, energy & momentum, rotation,
 * gravitation, oscillations, waves & sound, fluids, thermodynamics,
 * electricity, magnetism, AC circuits, optics, modern physics, constants.
 * Sign conventions and classic pitfalls are part of every entry.
 */
object PhysicsReference {

    /** SI constants — exactly the CODATA-2018 fixed values. */
    object Constants {
        const val C = 299_792_458.0            // سرعة الضوء (م/ث) — معرفة بالتعريف
        const val G = 9.80665                  // التسارع الجذبي القياسي (م/ث²)
        const val NEWTON_G = 6.67430e-11        // ثابت التجاذب الكوني (N·m²/kg²) —
        // CODATA-2018 measured (not fixed) value; 2026-12-06 review fixed 6.674e-11
        const val PLANCK = 6.62607015e-34      // بلانك (J·s) — معرفة بالتعريف
        const val HBAR = 1.054571817e-34       // بلانك المخفض ħ (J·s)
        const val KB = 1.380649e-23            // بولتزمان (J/K) — معرفة بالتعريف
        const val NA = 6.02214076e23           // أفوجادرو (1/mol) — معرفة بالتعريف
        const val RGAS = 8.314462618           // الغازات R (J/mol·K)
        const val RGAS_L = 0.082057366080960   // R بوحدة L·atm/(mol·K)
        const val E_CHARGE = 1.602176634e-19   // شحنة الإلكترون (C) — معرفة بالتعريف
        const val M_E = 9.1093837015e-31       // كتلة الإلكترون (kg)
        const val M_P = 1.67262192369e-27      // كتلة البروتون (kg)
        const val EPSILON0 = 8.8541878128e-12  // نفاذية الفراغ الكهربائية (F/m)
        const val MU0 = 1.25663706212e-6       // نفاذية الفراغ المغناطيسية (H/m) ≈ 4π×10⁻⁷
        const val FARADAY = 96485.33212        // ثابت فاراداي (C/mol)
        const val EV = 1.602176634e-19         // 1 eV بوحدة الجول
        const val ATM = 101_325.0              // ضغط جوي قياسي (Pa)
        const val SOUND_AIR = 343.0            // سرعة الصوت في الهواء عند 20°C (م/ث)
        const val WATER_DENSITY = 1000.0       // كثافة الماء (kg/m³)
        const val WATER_HEAT = 4186.0          // السعة الحرارية النوعية للماء (J/kg·K)
        const val LATENT_VAPOR = 2_260_000.0   // حرارة تبخر الماء (J/kg)
        const val LATENT_FUSION = 334_000.0    // حرارة انصهار الجليد (J/kg)
        // 2026-12-07 expansion — CODATA-2018 measured values:
        const val STEFAN_BOLTZMANN = 5.670374419e-8 // σ (W/m²·K⁴)
        const val WIEN_B = 2.897771955e-3      // ثابت وين b (m·K)
        const val AMU_MEV = 931.49410242       // طاقة 1 وحدة كتل ذرية (MeV)
    }

    val RULES: List<ScienceRule> = listOf(
        // ============================================================ الحركة
        ScienceRule(
            id = "phys.kinematics.uniform-accel",
            domain = ScienceDomain.PHYSICS, topic = "التحرك",
            title = "معادلات الحركة المتسارع (بدون زمن)",
            formula = "v² = v₀² + 2aΔx؛ v = v₀ + a t؛ Δx = v₀ t + ½ a t²؛ Δx = ((v₀ + v)÷2) t",
            statement = "المعادلات الكينماتيكية الثلاث لحركة مستقيمة بتسارع ثابت.",
            variables = "v₀ السرعة الابتدائية، v النهائية، a التسارع، t الزمن، Δx المسافة.",
            conditions = "تصلح للتسارع الثابت فقط؛ السقوط الحر: a = g ≈ 9.81 م/ث² لأعلى موجبًا إذا اخترت الاتجاه لأعلى.",
            triggers = listOf("معادلات الحركة", "kinematics", "v مربع", "سرعة نهائية", "equations of motion", "suvat"),
        ),
        ScienceRule(
            id = "phys.kinematics.projectile",
            domain = ScienceDomain.PHYSICS, topic = "التحرك",
            title = "القذائف (المقذوفات)",
            formula = "المسافة الأفقية: R = v₀² sin 2θ ÷ g؛ أقصى ارتفاع: H = v₀² sin²θ ÷ 2g؛ الزمن الكلي: T = 2 v₀ sin θ ÷ g",
            statement = "تفكيك الحركة القذرية إلى أفقية منتظمة ورأسية متسارعة بالجاذبية.",
            variables = "v₀ سرعة القذف، θ زاوية القذف عن الأفق، g ≈ 9.81.",
            conditions = "أقصى مدى عند θ = 45°؛ الزوايا المتتامة (30° و60°) تعطي نفس المدى دون مقاومة الهواء.",
            triggers = listOf("قذيفة", "مقذوف", "مدى القذيفة", "projectile", "زاوية القذف"),
        ),
        ScienceRule(
            id = "phys.kinematics.relative-velocity",
            domain = ScienceDomain.PHYSICS, topic = "التحرك",
            title = "السرعة النسبية",
            formula = "v(A بالنسبة لـ B) = v(A) − v(B) (جمع متجهي)",
            statement = "سرعة جسم بالنسبة لجسم آخر هي الفرق المتجهي للسرعتين.",
            variables = "الجمع أو الطرح متجهي دائمًا.",
            conditions = "المركبات على نفس المحور تطرح مباشرة؛ على محورين تتطلب تحليل مركبات.",
            triggers = listOf("سرعة نسبية", "relative velocity", "بالنسبة الى"),
        ),
        ScienceRule(
            id = "phys.dynamics.newton-laws",
            domain = ScienceDomain.PHYSICS, topic = "الديناميكا",
            title = "قوانين نيوتن الثلاثة",
            formula = "الأول: ΣF = 0 ⇒ v ثابتة؛ الثاني: ΣF = m a؛ الثالث: F(A على B) = −F(B على A)",
            statement = "الأساس الكامل للديناميكا: القصور، العلاقة بين القوة والتسارع، وتعادل الفعل ورد الفعل.",
            variables = "F بالنيوتن، m بالكيلوجرام، a بـ م/ث².",
            conditions = "القوى قيم متجهية — اجمعها مركبيًا؛ الوزن W = m g قوة جذب وليست كتلة.",
            triggers = listOf("قوانين نيوتن", "القانون الثاني", "f=ma", "newton laws", "فعل ورد فعل", "القصور"),
        ),
        ScienceRule(
            id = "phys.dynamics.friction",
            domain = ScienceDomain.PHYSICS, topic = "الديناميكا",
            title = "قوى الاحتكاك",
            formula = "الاحتكاك الحركي: f = µₖ N؛ الأقصى السكوني: f ≤ µₛ N؛ على ميل: N = m g cos θ والمركبة الدافعة = m g sin θ",
            statement = "الاحتكاك يعاكس الحركة ويقاس بمعامل مضروب في القوة العمودية على السطح.",
            variables = "µ معامل الاحتكاك (بلا وحدة)، N القوة العمودية بالنيوتن.",
            conditions = "الاحتكاك السكوني متغير حتى حده الأقصى؛ عند بدء الحركة يقل عادة (µₖ < µₛ).",
            triggers = listOf("احتكاك", "معامل الاحتكاك", "مستوي مائل", "friction", "inclined plane", "ميو"),
        ),
        ScienceRule(
            id = "phys.dynamics.centripetal",
            domain = ScienceDomain.PHYSICS, topic = "الديناميكا",
            title = "القوة والتسارع الجذبي المركزي",
            formula = "a = v² ÷ r = ω² r؛ F = m v² ÷ r؛ ω = v ÷ r = 2π f",
            statement = "الحركة الدائرية المنتظمة تحتاج قوة دائمة التجهيز نحو المركز.",
            variables = "r نصف نصف القطر، ω السرعة الزاوية بالراديان/ث.",
            conditions = "القوة الجذبية صفر عند انفصال الجسم؛ في القمم والوديان الدائرية اجمع الجاذبية ورد التماس.",
            triggers = listOf("مركزي", "حركة دائرية", "centripetal", "السرعة الزاوية", "angular velocity"),
        ),
        ScienceRule(
            id = "phys.energy.work",
            domain = ScienceDomain.PHYSICS, topic = "الطاقة",
            title = "الشغل والقدرة",
            formula = "W = F × d × cos θ؛ القدرة P = W ÷ t = F × v؛ 1 واط = جول/ث",
            statement = "الشغل حاصل ضرب القوة في الإزاحة في إسقاط القوة على الاتجاه.",
            variables = "θ الزاوية بين القوة والإزاحة؛ cos 90° = 0 ⇒ قوة عمودية لا شغل لها.",
            conditions = "الشغل قد يكون سالبًا (الاحتكاك مثالًا)؛ القدرة الكفاءة = الناتج÷الدخل × 100%.",
            triggers = listOf("الشغل", "قدرة", "كفاءة", "work", "power", "watt"),
        ),
        ScienceRule(
            id = "phys.energy.kinetic-potential",
            domain = ScienceDomain.PHYSICS, topic = "الطاقة",
            title = "الطاقة الحركية والكمونية",
            formula = "KE = ½ m v²؛ الجاذبية: PE = m g h؛ النابض: PE = ½ k x²",
            statement = "أشكال الطاقة الميكانيكية الثلاثة الأساسية.",
            variables = "k ثابت النابض بـ N/m، x الاستطالة من وضع الاتزان.",
            conditions = "الكمونية نسبية: تُقاس من مستوى مرجعي تختاره (سطح الأرض عادة).",
            triggers = listOf("طاقة حركية", "طاقة كامنة", "kinetic energy", "potential energy", "نابض", "spring"),
        ),
        ScienceRule(
            id = "phys.energy.conservation",
            domain = ScienceDomain.PHYSICS, topic = "الطاقة",
            title = "حفظ الطاقة الميكانيكية",
            formula = "KE₁ + PE₁ = KE₂ + PE₂ (دون احتكاك)؛ مع الاحتكاك: KE₁+PE₁ = KE₂+PE₂ + W_احتكاك",
            statement = "مجموع الطاقات الميكانيكية ثابت في غياب القوى غير المحافظة.",
            variables = "الشغل الذي تفقده القوى غير المحافظة يتحول إلى حرارة.",
            conditions = "احتكاك الهواء يفقد الطاقة — الأرقام النظرية حد أعلى.",
            triggers = listOf("حفظ الطاقة", "استمرار الطاقة", "conservation of energy", "الطاقة الميكانيكية"),
        ),
        ScienceRule(
            id = "phys.momentum.impulse",
            domain = ScienceDomain.PHYSICS, topic = "الزخم",
            title = "الزخم والدفع",
            formula = "p = m v؛ الدفع J = F × Δt = Δp (تغير الزخم)",
            statement = "الزخم كمية متحفظة؛ الدفع هو التغيير المطبق عليها.",
            variables = "p بالكيلوجرام·م/ث؛ النيوتن·ث = وحدة الزخم.",
            conditions = "زيادة زمن التصادم تقلص القوة لنفس التغيير (أساس الوسائد الهوائية).",
            triggers = listOf("زخم", "دفع", "impulse", "momentum", "p=mv"),
        ),
        ScienceRule(
            id = "phys.momentum.conservation-collisions",
            domain = ScienceDomain.PHYSICS, topic = "الزخم",
            title = "حفظ الزخم والتصادمات",
            formula = "m₁v₁ + m₂v₂ = m₁v₁′ + m₂v₂′؛ مرن بالكامل: يُحفظ الزخم وKE؛ غير مرن تمامًا: الجسمان يلتصقان v′ مشتركة",
            statement = "الزخم يُحفظ دائمًا في نظام مغلق؛ الطاقة الحركية تُحفظ فقط في التصادم المرن.",
            variables = "علامات السرعات تتبع الاتجاه — عين اتجاهًا موجبًا قبل الحل.",
            conditions = "في التصادم المرن البحت بين م₁ وm₂ الساكنة: v₁′ = ((m₁−m₂)÷(m₁+m₂)) v₁.",
            triggers = listOf("تصادم", "حفظ الزخم", "collision", "مرن", "elastic", "يلتصقان"),
        ),
        ScienceRule(
            id = "phys.rotation.torque",
            domain = ScienceDomain.PHYSICS, topic = "الدوران",
            title = "العزم وقوانين الدوران",
            formula = "التحريك τ = r F sin θ؛ الصمود I (نقطة: I = m r²)؛ τ = I α؛ الزخم الزاوي L = I ω",
            statement = "مكافئات الدوران لقوانين نيوتن: التحريك ينتج تسارعًا زاويًا عبر الصمود.",
            variables = "r ذراع العزم (عمودي على القوة)، α التسارع الزاوي.",
            conditions = "الاتزان: مجموع التحريكات = 0 ومجموع القوى = 0 معًا.",
            triggers = listOf("عزم", "تحريك", "صمود", "الزخم الزاوي", "torque", "moment of inertia", "angular momentum"),
        ),
        ScienceRule(
            id = "phys.gravity.newton-kepler",
            domain = ScienceDomain.PHYSICS, topic = "الجاذبية",
            title = "قانون التجاذب الكوني والأفلاك",
            formula = "F = G M m ÷ r²؛ سرعة المدار: v = √(G M ÷ r)؛ كبلر الثالث: T² ∝ r³",
            statement = "الجاذبية بين كتلتين وسرعة الدوران المداري وقانون كبلر.",
            variables = "G = 6.674×10⁻¹¹ N·m²/kg²؛ r المسافة بين المركزين.",
            conditions = "سرعة الإفلات: v = √(2GM÷r) — أكبر من سرعة المدار بمقدار √2.",
            triggers = listOf("جاذبية كونية", "مدار", "سرعة المدار", "كبلر", "gravitation", "orbital", "escape velocity", "كبلر"),
        ),

        // ============================================================ الاهتزاز والموجات
        ScienceRule(
            id = "phys.oscillations.shm",
            domain = ScienceDomain.PHYSICS, topic = "الاهتزاز",
            title = "الحركة التوافقية البسيطة",
            formula = "x = A cos(ωt + φ)؛ ω = 2π f؛ النابض: T = 2π √(m ÷ k)؛ البندول البسيط: T = 2π √(L ÷ g)",
            statement = "الاهتزاز التوافقي وقاعدتا الدور الكلاسيكيتان.",
            variables = "A السعة، φ الطور الابتدائي، L طول البندول.",
            conditions = "البندول صالح للتقريب للزوايا الصغيرة (<15°)؛ الدور لا يعتمد على الكتلة في البندول.",
            triggers = listOf("اهتزاز", "بندول", "نابض الدور", "توليفة", "pendulum", "shm", "simple harmonic"),
        ),
        ScienceRule(
            id = "phys.waves.wave-basics",
            domain = ScienceDomain.PHYSICS, topic = "الموجات",
            title = "الأساسيات الموجية",
            formula = "v = f × λ؛ f = 1 ÷ T؛ على وتر: v = √(T ÷ µ) حيث µ الكثافة الخطية",
            statement = "علاقة السرعة بالتردد والطول الموجي لكل أنواع الموجات.",
            variables = "λ الطول الموجي بالمتر، f بالهرتز.",
            conditions = "التردد لا يتغير عند انتقال الموجة بين وسائط — يتغير الطول الموجي والسرعة.",
            triggers = listOf("طول موجي", "تردد", "سرعة الموجة", "wavelength", "frequency", "v=f lambda"),
        ),
        ScienceRule(
            id = "phys.waves.standing-doppler",
            domain = ScienceDomain.PHYSICS, topic = "الموجات",
            title = "الموجات الواقفة وتأثير دوبلر",
            formula = "واقفة على وتر طرفين ثابتين: λ = 2L ÷ n، f = n v ÷ 2L؛ دوبلر: f′ = f (v ± v_مستقبل) ÷ (v ∓ v_مصدر)",
            statement = "التوافقيات على الأوتار والأنابيب، وتغير التردد الظاهري مع الحركة.",
            variables = "n رقم التوافقية (1 الأساس)؛ الإشارات: الاقتراب يرفع التردد.",
            conditions = "الأنبوب المغلق المفتوح: توافقيات فردية فقط f = (2n−1) v ÷ 4L.",
            triggers = listOf("موجة واقفة", "توافقيات", "دوبلر", "standing wave", "harmonics", "doppler", "انبوب"),
        ),
        ScienceRule(
            id = "phys.sound.intensity",
            domain = ScienceDomain.PHYSICS, topic = "الصوت",
            title = "شدة الصوت ومستواه",
            formula = "β = 10 log₁₀(I ÷ I₀) حيث I₀ = 10⁻¹² واط/م²؛ Δβ = 10 log₁₀(I₂ ÷ I₁)",
            statement = "مقياس الديسيبل اللوغاريتمي لشدة الصوت.",
            variables = "I₀ حد السمع البشري المرجعي.",
            conditions = "مضاعفة الشدة تضيف 3 ديسيبل؛ عشرة أضعاف تضيف 10 ديسيبل.",
            triggers = listOf("ديسيبل", "شدة الصوت", "decibel", "sound intensity", "مستوى الصوت"),
        ),

        // ============================================================ السوائل
        ScienceRule(
            id = "phys.fluids.pressure",
            domain = ScienceDomain.PHYSICS, topic = "السوائل",
            title = "الضغط الهيدروستاتيكي وباسكال",
            formula = "P = P₀ + ρ g h؛ الضغط P = F ÷ A (باسكال)؛ باسكال: تغير الضغط ينتقل كاملًا لكل أجزاء السائل",
            statement = "الضغط في سائل ساكن يزيد خطيًا مع العمق.",
            variables = "ρ كثافة السائل، h العمق تحت السطح الحر.",
            conditions = "الضغط يعتمد على العمق لا الشكل ولا الكم؛ الرافعة الهيدروليكية تطبق باسكال.",
            triggers = listOf("ضغط", "هيدروستاتيكي", "باسكال", "pressure", "hydrostatic", "عمق"),
        ),
        ScienceRule(
            id = "phys.fluids.archimedes-bernoulli",
            domain = ScienceDomain.PHYSICS, topic = "السوائل",
            title = "أرخميدس وبرنولي والاستمرارية",
            formula = "قوة الطفو = ρ_سائل × g × V_مغمورة؛ برنولي: P + ½ρv² + ρgh = ثابت؛ الاستمرارية: A₁v₁ = A₂v₂",
            statement = "الطفو، ومعادلة الطاقة للسوائل، وحفظ معدل التدفق.",
            variables = "V المغمور هو حجم السائل المزاح.",
            conditions = "برنولي صالحة للسوائل المثالية غير اللزجة المستقرة؛ الطفو إذا تجاوزت الكثافة وزن الجسم يطفو.",
            triggers = listOf("ارخميدس", "طفو", "برنولي", "استمرارية", "archimedes", "buoyancy", "bernoulli", "تدفق"),
        ),

        // ============================================================ الحرارة
        ScienceRule(
            id = "phys.thermo.heat-transfer",
            domain = ScienceDomain.PHYSICS, topic = "الحرارة",
            title = "الحرارة والسعة الحرارية والتحولات",
            formula = "تسخين: Q = m c ΔT؛ تحول طوري: Q = m L (انصهار/تبخر)",
            statement = "حساب الحرارة اللازمة للتسخين أو التحول الطوري؛ المنحنى الحراري يجمع الاثنين.",
            variables = "c السعة النوعية (ماء: 4186 J/kg·K)، L الحرارة الكامنة.",
            conditions = "خلال التحول الطوري تبقى درجة الحرارة ثابتة رغم استمرار التسخين.",
            triggers = listOf("سعة حرارية", "حرارة كامنة", "انصهار", "تبخر", "specific heat", "latent heat", "q=mc"),
        ),
        ScienceRule(
            id = "phys.thermo.expansion",
            domain = ScienceDomain.PHYSICS, topic = "الحرارة",
            title = "التمدد الحراري",
            formula = "خطي: ΔL = α L₀ ΔT؛ حجمي: ΔV = β V₀ ΔT حيث β ≈ 3α",
            statement = "زيادة أبعاد الأجسام مع الحرارة بمعامل تمدد خاص بالمادة.",
            variables = "α معامل التمدد الخطي (K⁻¹).",
            conditions = "فجوات الجسور والسكك تُبنى بهذه الحقيقة؛ الماء الشاذ بين 0-4°C يتقلص عند التسخين.",
            triggers = listOf("تمدد", "التمدد الحراري", "thermal expansion", "معامل تمدد"),
        ),
        ScienceRule(
            id = "phys.thermo.ideal-gas",
            domain = ScienceDomain.PHYSICS, topic = "الحرارة",
            title = "قوانين الغاز المثالي",
            formula = "PV = n R T = N k_B T؛ القوانين الجزئية: بويل PV ثابت (T ثابت)، شارل V÷T ثابت، غي لوساك P÷T ثابت؛ القانون العام: P₁V₁÷T₁ = P₂V₂÷T₂",
            statement = "معادلة الحالة للغاز المثالي وقوانين التحولات الثلاثة.",
            variables = "R = 8.314 J/mol·K = 0.0821 L·atm/mol·K؛ T بالكلفن دائمًا.",
            conditions = "الخطأ الأشيع: استخدام سيليزي بدل كلفن؛ STP: 0°C و1 atm، الحجم المولي ≈ 22.4 L.",
            triggers = listOf("غاز مثالي", "pv=nrt", "بويل", "شارل", "ideal gas", "boyle", "charles law", "قانون الغاز"),
        ),
        ScienceRule(
            id = "phys.thermo.laws-entropy",
            domain = ScienceDomain.PHYSICS, topic = "الحرارة",
            title = "قوانين الديناميكا الحرارية والإنتروبيا",
            formula = "الأول: ΔU = Q − W (W شغل النظام على المحيط)؛ الثاني: ΔS_universe ≥ 0؛ الكفاءة العظمى (كارنو): η = 1 − T_c ÷ T_h",
            statement = "حفظ الطاقة الداخلية، واتجاه العمليات الطبيعية، والحد الأعلى للكفاءة.",
            variables = "T بالكلفن مطلقًا في النسب؛ Q سالبة عند الفقد.",
            conditions = "لا آلة تخطي كارنو؛ الإنتروبيا تزيد في النظام المعزول دائمًا (الاتجاه الإحصائي).",
            triggers = listOf("ديناميكا حرارية", "اينتروبيا", "القانون الاول", "كارنو", "thermodynamics", "entropy", "carnot", "كفاءة"),
        ),

        // ============================================================ الكهرباء الساكنة
        ScienceRule(
            id = "phys.electric.coulomb-field",
            domain = ScienceDomain.PHYSICS, topic = "الكهرباء الساكنة",
            title = "قانون كولوم والمجال الكهربائي",
            formula = "F = k q₁q₂ ÷ r² حيث k = 1÷(4π ε₀) ≈ 8.99×10⁹ N·m²/C²؛ المجال E = F ÷ q = k Q ÷ r²",
            statement = "القوة بين شحنتين نقطيتين وعلاقة المجال بشحنة الاختبار.",
            variables = "r بين مركزي الشحنتين؛ القوة تجاذبية بين مختلفين وتنافرية بين متماثلي الإشارة.",
            conditions = "صالح للشحنات النقطية؛ المجال يوجه نحو الشحنة السالبة ويخرج من الموجبة.",
            triggers = listOf("كولوم", "القوة الكهربائية", "المجال الكهربائي", "coulomb", "electric field"),
        ),
        ScienceRule(
            id = "phys.electric.potential-capacitance",
            domain = ScienceDomain.PHYSICS, topic = "الكهرباء الساكنة",
            title = "الكمون الكهربائي والمكثفات",
            formula = "V = k q ÷ r؛ C = Q ÷ V؛ المتوازي الصفيحة: C = ε₀ A ÷ d؛ التوالي: 1÷C = Σ 1÷Cᵢ؛ التوازي: C = Σ Cᵢ؛ الطاقة U = ½ C V²",
            statement = "الكمون جول لكل كولوم؛ تجميع المكثفات معاكس للمقاومات.",
            variables = "U الطاقة المخزنة في المجال الكهربائي.",
            conditions = "في التوالي الشحنة واحدة والجهد يقسم؛ في التوازي الجهد واحد والشحنة تقسم.",
            triggers = listOf("كمون", "جهد كهربائي", "مكثف", "سعة", "capacitor", "capacitance", "potential"),
        ),

        // ============================================================ التيار والدارات
        ScienceRule(
            id = "phys.circuits.ohm-resistance",
            domain = ScienceDomain.PHYSICS, topic = "الدارات",
            title = "قانون أوم والمقاومات",
            formula = "V = I R؛ المقاومة النوعية: R = ρ L ÷ A؛ التوالي: R = Σ Rᵢ؛ التوازي: 1÷R = Σ 1÷Rᵢ (اثنتان: R₁R₂÷(R₁+R₂))",
            statement = "أساس التحليل الكهربائي وتجميع المقاومات.",
            variables = "I التيار بالأمبير، V بالفولت، R بالأوم.",
            conditions = "المواد الأومية فقط تحترم خطية أوم؛ التوازي يعطي مقاومة أقل من أصغر مقاومة.",
            triggers = listOf("اوم", "مقاومة", "توالي توازي", "ohm", "resistance", "series parallel"),
        ),
        ScienceRule(
            id = "phys.circuits.power-joule",
            domain = ScienceDomain.PHYSICS, topic = "الدارات",
            title = "القدرة الكهربائية",
            formula = "P = V I = I² R = V² ÷ R؛ الحرارة المولدة: Q = I² R t (تأثير جول)",
            statement = "القدرة المستهلكة والحرارة المولدة في مقاومة.",
            variables = "الواط = فولت × أمبير؛ 1 kWh = 3.6×10⁶ J.",
            conditions = "اختر الصيغة حسب المعلوم: I ثابت في التوالي ⇒ استخدم I²R.",
            triggers = listOf("قدرة كهربائية", "تأثير جول", "الكهرباء قدرة", "electrical power", "joule heating"),
        ),
        ScienceRule(
            id = "phys.circuits.emf-kirchhoff",
            domain = ScienceDomain.PHYSICS, topic = "الدارات",
            title = "القوة الدافعة وقانونا كيرشوف",
            formula = "V_طرفي = ε − I r (داخلي)؛ العقدة: ΣI_dاخل = ΣI_خارج؛ الحلقة: ΣV = 0",
            statement = "المقاومة الداخلية للبطارية وقاعدة العقد والحلقة لتحليل أي دارة.",
            variables = "r المقاومة الداخلية؛ ε القوة الدافعة الكهربائية.",
            conditions = "اتجاهات افتراضية عشوائية مسموحة — القيمة السالبة تعني عكس الاتجاه الحقيقي.",
            triggers = listOf("قوة دافعة", "كيرشوف", "مقاومة داخلية", "kirchhoff", "emf", "internal resistance"),
        ),
        ScienceRule(
            id = "phys.circuits.rc",
            domain = ScienceDomain.PHYSICS, topic = "الدارات",
            title = "الدارة RC (الزمن المميز)",
            formula = "τ = R C؛ الشحن: V_C(t) = V₀(1 − e^(−t÷τ))؛ التفريغ: V_C(t) = V₀ e^(−t÷τ)؛ بعد 5τ يعتبر التمام الكامل",
            statement = "شحن وتفريغ المكثف عبر مقاومة وثابت الزمن.",
            variables = "τ بالثواني = أوم × فاراد.",
            conditions = "عند t = τ يبلغ الشحن 63.2% أو يبقى 36.8% في التفريغ.",
            triggers = listOf("ثابت الزمن", "شحن المكثف", "rc circuit", "time constant"),
        ),

        // ============================================================ المغناطيسية
        ScienceRule(
            id = "phys.magnetism.force-on-charge-wire",
            domain = ScienceDomain.PHYSICS, topic = "المغناطيسية",
            title = "القوة المغناطيسية",
            formula = "على شحنة: F = q v B sin θ؛ على سلك: F = B I L sin θ؛ عزم لفافة: τ = N B I A sin θ",
            statement = "القوة على متحرك في مجال مغناطيسي، عمودية دائمًا على v وB معًا (اليد اليمنى).",
            variables = "θ الزاوية بين السرعة والمجال؛ قوة صفر عند التوازي مع B.",
            conditions = "لا تغيير في الطاقة الحركية من المجال المغناطيسي البحت — يغير الاتجاه فقط.",
            triggers = listOf("قوة مغناطيسية", "شحنة في مجال", "لفافة", "magnetic force", "lorentz", "solenoid torque"),
        ),
        ScienceRule(
            id = "phys.magnetism.fields",
            domain = ScienceDomain.PHYSICS, topic = "المغناطيسية",
            title = "المجالات المغناطيسية المصدرية",
            formula = "سلك طويل: B = µ₀ I ÷ (2π r)؛ مركز لفافة: B = µ₀ N I ÷ L",
            statement = "المجال حول سلك مستقيم وداخل لفافة.",
            variables = "r البعد عن السلك، N عدد اللفات، L طول اللفافة.",
            conditions = "الصيغ تقريبية للحدود الطويلة/الكثيفة.",
            triggers = listOf("مجال سلك", "مجال لفافة", "magnetic field wire", "مركز اللفافة"),
        ),
        ScienceRule(
            id = "phys.magnetism.induction",
            domain = ScienceDomain.PHYSICS, topic = "المغناطيسية",
            title = "الحث الكهرومغناطيسي",
            formula = "فاراداي: ε = −N ΔΦ ÷ Δt؛ التدفق Φ = B A cos θ؛ المحرض ε = −L ΔI ÷ Δt؛ المحول: V₂÷V₁ = N₂÷N₁",
            statement = "التدفق المتغير يولد قوة دافعة معاكسة للتغير (لينز).",
            variables = "θ الزاوية بين B والعمودي على المستوى.",
            conditions = "إشارة لينز تحفظ الطاقة: التيار المستحث يعاكس سببه دائمًا.",
            triggers = listOf("حث", "فاراداي", "لينز", "تدفق مغناطيسي", "محول", "induction", "faraday", "lenz", "transformer"),
        ),

        // ============================================================ التيار المتردد
        ScienceRule(
            id = "phys.ac.rlc",
            domain = ScienceDomain.PHYSICS, topic = "التيار المتردد",
            title = "الدارة RLC والرنين",
            formula = "V_rms = V₀ ÷ √2؛ X_L = 2π f L؛ X_C = 1 ÷ (2π f C)؛ الممانعة Z = √(R² + (X_L − X_C)²)؛ الرنين f₀ = 1 ÷ (2π √(L C))",
            statement = "التيار المتردد: قيم فعالة، مقاومة تفاعلية، ورنين توافقي.",
            variables = "Z بالأوم تحل محل R في قانون أوم: I = V ÷ Z.",
            conditions = "عند الرنين X_L = X_C فتصير الدارة أومية بحتة وتعظم التيار.",
            triggers = listOf("تيار متردد", "ممانعة", "رنين", "قيمة فعالة", "impedance", "rms", "resonance", "rlc"),
        ),

        // ============================================================ البصريات
        ScienceRule(
            id = "phys.optics.reflection-refraction",
            domain = ScienceDomain.PHYSICS, topic = "البصريات",
            title = "الانعكاس والانكسار",
            formula = "الانعكاس: زاوية السقوط = زاوية الانعكاس؛ سنيل: n₁ sin θ₁ = n₂ sin θ₂؛ n = c ÷ v_الوسط؛ الزاوية الحرجة: sin θ_c = n₂ ÷ n₁ (n₁ > n₂)",
            statement = "قوانين الانعكاس والانكسار ومعامل الانكسار والانعكاس الكلي الداخلي.",
            variables = "n معامل الانكسار نسبة سرعة الضوء في الفراغ إلى الوسط.",
            conditions = "الزاوية تُقاس من العمودي لا من السطح — الخطأ الأشيع.",
            triggers = listOf("انكسار", "انعكاس", "سنيل", "زاوية حرجة", "انعكاس كلي", "snell", "refraction", "critical angle"),
        ),
        ScienceRule(
            id = "phys.optics.lens-mirror",
            domain = ScienceDomain.PHYSICS, topic = "البصريات",
            title = "معادلة العدسات والمرايا",
            formula = "1÷f = 1÷d_o + 1÷d_i؛ التكبير m = −d_i ÷ d_o = h_i ÷ h_o؛ قوة العدسة P = 1÷f (ديوبتر)",
            statement = "تكوين الصور عبر العدسات والمرايا الكروية.",
            variables = "d_o بعد الجسم، d_i بعد الصورة؛ f موجب للتجسيمية وسالب للمفرقة.",
            conditions = "الصورة الحقيقية d_i موجبة وتنعكس؛ الافتراضية سالبة؛ للمرآة المقعرة f موجب والمحدبة سالب.",
            triggers = listOf("عدسة", "مرايا", "تكبير", "صورة حقيقية", "lens", "mirror", "magnification", "ديوبتر"),
        ),
        ScienceRule(
            id = "phys.optics.interference-diffraction",
            domain = ScienceDomain.PHYSICS, topic = "البصريات",
            title = "التدفق والانعراج",
            formula = "شقّان: d sin θ = m λ (استدعام) و d sin θ = (m+½) λ (هدم)؛ الشبكة: d sin θ = mλ؛ الشق المفرد: a sin θ = mλ (هدم)",
            statement = "أنماط التدفق للضوء المتماسك وإظهار طبيعته الموجية.",
            variables = "d المسافة بين الشقين، a عرض الشق، m ترتيب الحد.",
            conditions = "الشق المفرد عكس الشقين: الصفر عند صحيح مضاعفات الطول الموجي.",
            triggers = listOf("تدفق", "انعراج", "شقين", "شبكة", "interference", "diffraction", "double slit", "grating"),
        ),

        // ============================================================ الفيزياء الحديثة
        ScienceRule(
            id = "phys.modern.photoelectric",
            domain = ScienceDomain.PHYSICS, topic = "الفيزياء الحديثة",
            title = "الظاهرة الكهروضوئية",
            formula = "E الفوتون = h f = h c ÷ λ؛ معادلة أينشتاين: h f = φ + KE_max؛ التردد الحدي: f₀ = φ ÷ h",
            statement = "الفوتون يمنح إلكترونًا واحدًا طاقته كاملة؛ الطاقة تحت العتبة لا تُطلق إلكترونًا مهما زادت الشدة.",
            variables = "φ دالة الشغل، h = 6.626×10⁻³⁴ J·s.",
            conditions = "الشدة ترفع عدد الإلكترونات لا طاقتها — الاكتشاف الذي أنكر الفيزياء الكلاسيكية.",
            triggers = listOf("كهروضوئية", "فوتون", "دالة الشغل", "photoelectric", "photon", "plank"),
        ),
        ScienceRule(
            id = "phys.modern.debroglie-massenergy",
            domain = ScienceDomain.PHYSICS, topic = "الفيزياء الحديثة",
            title = "دي برولي والتعادل كتلة-طاقة",
            formula = "λ = h ÷ p = h ÷ (m v)؛ E = m c²؛ الطاقة الحركية النسبية = (γ − 1) m c²",
            statement = "الطبيعة المزدوجة للمادة والتكافؤ بين الكتلة والطاقة.",
            variables = "p الزخم؛ c ≈ 3×10⁸ م/ث.",
            conditions = "للإلكترون المعجل عبر جهد V: λ = h ÷ √(2 m e V).",
            triggers = listOf("دي برولي", "الطول الموجي للمادة", "التعادل", "de broglie", "e=mc2", "mass energy"),
        ),
        ScienceRule(
            id = "phys.modern.relativity",
            domain = ScienceDomain.PHYSICS, topic = "الفيزياء الحديثة",
            title = "النسبية الخاصة (تمدد الزمن وتقلص الطول)",
            formula = "γ = 1 ÷ √(1 − v²÷c²)؛ Δt = γ Δt₀؛ L = L₀ ÷ γ",
            statement = "زمن الجسم المتحرك يتمدد وطوله في اتجاه الحركة يتقلص بالنسبة للمراقب الساكن.",
            variables = "Δt₀ الزمن الخاص (في إطار الجسم نفسه)؛ L₀ الطول الخاص.",
            conditions = "غير ملحوظة إلا عند v يقارب c؛ سرعة الضوء حد أقصى لا يتجاوز.",
            triggers = listOf("نسبية", "تمدد الزمن", "تقلص الطول", "relativity", "time dilation", "lorentz"),
        ),
        ScienceRule(
            id = "phys.modern.radioactivity",
            domain = ScienceDomain.PHYSICS, topic = "الفيزياء الحديثة",
            title = "الإشعاع والاضمحلال والنصف العمر",
            formula = "N = N₀ e^(−λ t)؛ النصف العمر: t½ = ln 2 ÷ λ ≈ 0.693 ÷ λ؛ النشاط A = λ N",
            statement = "الاضمحلال الإشعاعي الأُسّي وحساب ما تبقى بعد زمن معين.",
            variables = "λ ثابت الاضمحلال؛ بعد n أنصاف أعمار: N = N₀ ÷ 2ⁿ.",
            conditions = "عملية إحصائية لا حتمية على المستوى الفردي؛ مستقلة عن الحرارة والضغط.",
            triggers = listOf("نصف عمر", "اضمحلال", "اشعاع", "نشاط", "half life", "radioactive decay", "activity"),
        ),
        ScienceRule(
            id = "phys.modern.nuclear-decay-types",
            domain = ScienceDomain.PHYSICS, topic = "الفيزياء الحديثة",
            title = "أنواع الإشعاع وموازنة المعادلات النووية",
            formula = "ألفا α: نواة هيليوم (A−4, Z−2)؛ بيتا −β: نيوترون يتحول بروتونًا (A ثابت، Z+1) + إلكترون؛ بيتا +β: Z−1 + بوزيترون؛ جاما γ: فوتون عالي الطاقة (A وZ ثابتان)",
            statement = "أنواع الإشعاع الثلاثة وقواعد موازنة الأعداد الكتلية والذرية في أي معادلة نووية.",
            variables = "A العدد الكتلي، Z العدد الذري — يجب موازنة كل منهما طرفًا بطرف.",
            conditions = "قدرة الاختراق: جاما > بيتا > ألفا؛ ألفا توقفها ورقة وبيتا لوح ألمنيوم وجاما رصاص سميك.",
            triggers = listOf("الفا بيتا جاما", "معادلة نووية", "موازنة نووية", "alpha beta gamma", "nuclear equation", "اشعاع انواع"),
        ),
        ScienceRule(
            id = "phys.modern.bohr",
            domain = ScienceDomain.PHYSICS, topic = "الفيزياء الحديثة",
            title = "مستويات الطاقة (نموذج بور)",
            formula = "E_n = −13.6 eV ÷ n² (الهيدروجين)؛ الفوتون المنبعث: E = 13.6 eV × (1÷n₁² − 1÷n₂²)",
            statement = "طاقة المستويات المكمّمة والانتقال بينها يصدر أو يمتص فوتونًا محدد الطاقة.",
            variables = "n = 1 هو المستوى الأرضي (-13.6 eV)؛ n→∞: 0 eV (التأين).",
            conditions = "دقيق للهيدروجين فقط؛ ذرات أخرى تحتاج تصحيحًا للشحنة النووية.",
            triggers = listOf("بور", "مستويات الطاقة", "هيدروجين طاقة", "bohr", "energy levels", "التأين"),
        ),
        ScienceRule(
            id = "phys.thermal.stefan-boltzmann",
            domain = ScienceDomain.PHYSICS, topic = "الحرارة والإشعاع",
            title = "الإشعاع الحراري (قانون ستيفان-بولتزمان)",
            formula = "P = e σ A T⁴؛ σ = 5.670374419×10⁻⁸ W/m²·K⁴ (CODATA-2018)",
            statement = "القدرة الكلية المشعة من جسم أسود (أو رمادي بمعامل الانبعاث e) بالاتجاهات كلها.",
            variables = "P القدرة (W)، e معامل الانبعاث (0→1؛ الجسم الأسود e = 1)، A المساحة (m²)، T الحرارة المطلقة (K).",
            conditions = "T بالكلفن حصرًا — درجة مئوية تكسر القانون (T⁴)؛ صالح للإشعاع الكلي عبر كل الأطوال الموجية؛ الوجهان: إذا كانت محاطة ببيئة T₀ فالصافي P = e σ A (T⁴ − T₀⁴).",
            triggers = listOf("ستيفان", "بولتزمان", "اشعاع حراري", "جسم اسود", "stefan", "boltzmann", "blackbody", "black body"),
        ),
        ScienceRule(
            id = "phys.thermal.wien",
            domain = ScienceDomain.PHYSICS, topic = "الحرارة والإشعاع",
            title = "قانون وين للإزاحة",
            formula = "λ_max = b ÷ T؛ b = 2.897771955×10⁻³ m·K (CODATA-2018)",
            statement = "الطول الموجي عند ذروة الطاقة المنبعقة من جسم أسود يتناسب عكسيًا مع حرارته المطلقة.",
            variables = "λ_max الطول الموجي عند الذروة (m)، T الحرارة المطلقة (K).",
            conditions = "يعطي الذروة في منحنى الطاقة لكل وحدة طول موجي (وليس عدد الفوتونات)؛ الشمس T ≈ 5800 K ⇒ λ_max ≈ 500 nm (ضوء مرئي).",
            triggers = listOf("وين", "اذاحة", "ذروة الاشعاع", "wien", "wavelength peak", "اذاحة وين"),
        ),
        ScienceRule(
            id = "phys.ac.transformer",
            domain = ScienceDomain.PHYSICS, topic = "الدارات الكهربائية",
            title = "المحول الكهربائي",
            formula = "V_s ÷ V_p = N_s ÷ N_p؛ I_s ÷ I_p = N_p ÷ N_s (بكفاءة 100%)",
            statement = "تحويل الجهد التيار المتردد بنسبة اللفات بين الابتدائي والثانوي.",
            variables = "V_p, V_s الجهود، N_p, N_s عدد اللفات، I_p, I_s التيارات.",
            conditions = "يعمل مع التيار المتردد فقط (تحريض مغناطيسي متغير)؛ القدرة المحفوظة: V_p I_p = V_s I_s عند الكفاءة الكاملة؛ رفع الجهد يخفض التيار بنفس النسبة.",
            triggers = listOf("محول", "نسبة اللفات", "رفع الجهد", "transformer", "voltage step", "لفات"),
        ),
        ScienceRule(
            id = "phys.ac.rms",
            domain = ScienceDomain.PHYSICS, topic = "الدارات الكهربائية",
            title = "القيم الفعالة للتيار المتردد (RMS)",
            formula = "V_rms = V₀ ÷ √2 ≈ 0.707 V₀؛ I_rms = I₀ ÷ √2؛ P_avg = V_rms × I_rms × cos φ",
            statement = "القيمة الفعالة تعادل التيار المستمر الذي يولد نفس الحرارة في مقاومة.",
            variables = "V₀, I₀ القيم العظمى (ذروة)، φ فرق الطور بين الجهد والتيار.",
            conditions = "موجة جيبية فقط (√2)؛ cos φ معامل القدرة — له المقاومة 1 وللمحاثة والمكثف أقل؛ قراءة أجهزة القياس AC هي RMS افتراضيًا.",
            triggers = listOf("rms", "قيمة فعالة", "تيار متردد", "معامل القدرة", "power factor", "ac voltage", "جهد فعالي"),
        ),
        ScienceRule(
            id = "phys.modern.mass-defect",
            domain = ScienceDomain.PHYSICS, topic = "الفيزياء الحديثة",
            title = "النقص الكتلي وطاقة الربط النووية",
            formula = "E_ربط = Δm c²؛ Δm = (Z m_p + N m_n − m_نواة)؛ 1 u ⇄ 931.49410242 MeV",
            statement = "كتلة النواة أقل من مجموع مكوناتها — الفرق صار طاقة تربط النواة.",
            variables = "Δm النقص الكتلي (kg أو u)، c سرعة الضوء، Z عدد البروتونات، N عدد النيوترونات.",
            conditions = "طاقة الربط لكل نيوكليون أقصاها عند الحديد-56؛ الانشطار والاندماج يتحركان نحو الحديد لتحرير الطاقة؛ حوّل الوحدات قبل الجمع: 1 u = 931.494 MeV.",
            triggers = listOf("نقص كتلي", "طاقة ربط", "انشطار", "اندماج", "mass defect", "binding energy", "fission fusion"),
        ),
        ScienceRule(
            id = "phys.modern.compton",
            domain = ScienceDomain.PHYSICS, topic = "الفيزياء الحديثة",
            title = "تأثير كومبتون",
            formula = "Δλ = λ′ − λ = (h ÷ m_e c) × (1 − cos θ)؛ h/(m_e c) = 2.4263102387×10⁻¹² m",
            statement = "الفوتون المشتت عن إلكترون حر يفقد طاقة فيطول طوله الموجي بمقدار يعتمد على زاوية التشتت فقط.",
            variables = "Δλ الإزاحة الموجية، θ زاوية التشتت، m_e كتلة الإلكترون، h ثابت بلانك.",
            conditions = "الإزاحة لا تعتمد على الطول الموجي الأصلي ولا على نوع المادة؛ أكبر إزاحة عند θ = 180° (ضعف طول كومبتون 4.85 pm)؛ صفر عند θ = 0°.",
            triggers = listOf("كومبتون", "تشتت الفوتون", "اذاحة موجية", "compton", "photon scattering"),
        ),
        ScienceRule(
            id = "phys.magnetism.torque-loop",
            domain = ScienceDomain.PHYSICS, topic = "المغناطيسية",
            title = "العزم على حلقة تيار في مجال مغناطيسي",
            formula = "τ = N B I A sin θ؛ العزم المغناطيسي: μ = N I A",
            statement = "حلقة تحمل تيارًا داخل مجال مغناطيسي تتعرض لعزم يميل لمحاذاتها مع المجال.",
            variables = "N عدد اللفات، B شدة المجال (T)، I التيار (A)، A مساحة الحلقة (m²)، θ الزاوية بين μ و B.",
            conditions = "أقصى عزم عند θ = 90°؛ صفر عند θ = 0° أو 180°؛ اتجاه μ بقاعدة اليد اليمنى (اتجاه دوران التيار).",
            triggers = listOf("عزم مغناطيسي", "حلقة تيار", "عزم محرك", "torque loop", "magnetic dipole", "محرك كهربائي"),
        ),
    )
}
