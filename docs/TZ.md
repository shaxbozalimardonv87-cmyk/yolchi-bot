# Yolchi Bot — Texnik topshiriq 3.0

Yangilangan sana: 2026-11-07. Holat: joriy suhbatdagi qarorlar asosida birlashtirilgan ishlab chiqish spetsifikatsiyasi.

## 1. Hujjat maqomi va ustuvorlik

Ushbu TZ eski ChatGPT kelishuvlari, D1–D14 qarorlari va foydalanuvchining keyingi tuzatishlarini birlashtiradi. So‘nggi aniq foydalanuvchi qarori eski talabdan ustun. [Qarorlar reyestri](DECISIONS.md) o‘zgarishlarni ko‘rsatadi.

«Tasdiqlangan talab» — foydalanuvchi bilan kelishilgan mahsulot xulqi. «Texnik loyiha» — talabni bajarish uchun ushbu hujjatda taklif etilgan model; uning nomlari va ichki tuzilishi xulqni o‘zgartirmasdan aniqlashtirilishi mumkin. «Sinovdan keyin» — tekshirilmagan imkoniyat yoki hali tanlanmagan texnologiya. Hujjat tayyorligi dastur ishlayotganini yoki benchmark o‘tganini anglatmaydi.

2026-11-07 kuni foydalanuvchi Phase 1 PoC kodini boshlashga ruxsat berdi. Real akkaunt/guruhlar hali tayyor emasligi sabab hozir lokal sinovlar bajariladi. Production’ga chiqarish ushbu ruxsat doirasiga kirmaydi.

Keyingi ko‘rsatma: foydalanuvchi butun botni Mini App bilan yozishga ruxsat berdi; avval kod, keyin test. Oldingi PoC darvozalari tekshirilmagan imkoniyatlarni production uchun tasdiqlashga aylanmaydi. Kodni fazalar bo‘yicha davom ettirish shu yangi ko‘rsatma bilan ruxsat etilgan.

## 2. Maqsad va doira

**R01.** Yo‘lovchi sifatida taksi izlayotgan mijozni haydovchining yo‘lovchi izlash taklifidan ajratish; mijoz so‘rovlarini haydovchilar uchun mos guruhlarga chiqarish.

**R02.** Bitta egasi va uning admin jamoasi uchun bitta tizim. Haydovchilarga Mini App akkaunti yoki alohida boshqaruv kabineti kerak emas. Multi-tenant servis, obuna, to‘lov, buyurtmani egallash va haydovchini mijozga biriktirish joriy doiraga kirmaydi.

**R03.** Alohida Telegram akkaunti orqali MTProto Userbot kiruvchi xabarlarni oladi. Oddiy Telegram bot chiqish va boshqaruv uchun ishlaydi. Admin Bot Mini App’ni Telegram ichida ochadi.

**R04.** Arxitektura 100 ta manba guruhga mo‘ljallanadi; mavjud kichik real sinov + 100 ta mantiqiy manba bilan sun’iy sinov qo‘llanadi. 500 guruh/500 msg/s va 1000 msg/s burst eski majburiy talab sifatida amal qilmaydi. Kelajakda kengaytirish imkoniyati saqlanadi.

## 3. Manba guruhlar va monitoring

**R05.** Userbot a’zo va xabarlarni o‘qishga haqli bo‘lgan guruhni boshqaruvga ulash mumkin. Manbada Userbot admin bo‘lishi shart emas. Tizim a’zolik, ro‘yxatga olish va monitoring holatini alohida biladi; noma’lum guruhni avtomatik ishlab chiqarish oqimiga qo‘shmaydi.

Guruhda Telegram ID, nom, mavjud username/havola, Userbot akkaunti, kontekst yo‘nalishi, a’zolik/access holati, monitoring boshi, oxirgi xabar vaqti va agregat hisoblagichlar bo‘ladi. Manbani qayta qo‘shish dublikat yozuv yaratmasligi kerak.

**R06.** Dastlab faqat qo‘shilganidan va monitoring faollashtirilganidan keyingi xabarlar olinadi. Monitoring boshlangan vaqt (`monitoring_started_at`) qayd etiladi. Oldingi tarixni import qilish yoki skanerlash funksiyasi bo‘lmaydi.

Monitoringdan oldin yuborilgan xabarning keyin kelgan tahriri ham eski xabarni import qilish uchun sabab bo‘lmaydi. Qo‘lda OFF davrida yuborilgan xabar ON davrida tahrirlanganida ham uning asl yuborilish davri tekshiriladi.

**R07.** Qo‘lda o‘chirish yangi xabarlarni olishni to‘xtatadi. Qayta yoqishda yangi faol davr boshlanadi; o‘chiq davrdagi xabarlar keyinchalik yig‘ilmaydi. Avval qabul qilingan yuborish navbati davom etadi.

**R08.** Texnik uzilish qo‘lda o‘chirishdan ajratiladi. Ulanish tiklanganda faqat monitoring faol bo‘lgan davrlardagi o‘tkazib yuborilgan xabarlar imkon qadar tiklanadi. Bir nechta yoqish/o‘chirish davri bo‘lsa, bitta oxirgi vaqt bilan cheklanmay, faol davrlar tarixi qo‘llanadi.

**R09.** Guruhdan chiqarish, access yo‘qolishi va sessiya muammosi holatda aks etadi, Super Adminlar ogohlantiriladi. Har manba ayni paytda aynan bitta Userbot akkauntiga biriktiriladi. Arxitektura kelajakda bir nechta akkauntga tayyor, ammo avtomatik akkaunt yaratmaydi yoki limitni aylanib o‘tmaydi.

## 4. Xabar turlari va filtrlash

**R10.** Alohida matn, matnli forward, matnli reply va ularning kuzatilgan tahrirlari qayta ishlanadi. Voice, audio, rasm, video, boshqa media hamda ularning captionlari v1’da chiqarilmaydi. Media faqat matnsiz agregat statistikada sanaladi; yuklab olish/OCR/transkripsiya yo‘q.

**R11.** Toifalar: `CUSTOMER_REQUEST`, `DRIVER_OFFER`, `ADVERTISEMENT`, `SPAM`, `OTHER`, `UNCERTAIN`.

Filtr Java’da deterministik ishlaydi: normalizatsiya → ibora va niyat → yo‘nalish/kontekst → mavjud son va vaqt → qaror. Lotin/kirill, o‘zbek/rus, qisqartma va imlo variantlari lug‘atlarda hisobga olinadi. «Kerak» so‘zining o‘zi yetarli emas: «mashina kerak» va «odam kerak» turli ma’no.

Normalizatsiya nusxada bajariladi. Saqlanadigan asl mijoz matni o‘zgartirilmaydi. Yo‘lovchi soni, telefon, jo‘nash vaqti yoki joyi matn/kontekstda bo‘lmasa uydirilmaydi.

**R12.** Reply konteksti faqat tizimda allaqachon mavjud, saqlash qoidalariga mos xabardan olinadi. O‘chirilgan yoki yo‘q kontekst uchun Telegram tarixi so‘ralmaydi. Keraksiz matnning tez o‘chirilishi sabab ayrim reply’lar noaniq qolishi mumkin; bu holatda admin tekshiruvi qo‘llanadi.

**R13.** Egasi, Super Admin va Admin kerakli toifaga yangi filtr iboralarini qo‘shishi mumkin. Saqlashda mavjud faol iboralar yangi versiyaga ko‘chiriladi. Bir toifadagi takrorlar tashlab ketiladi, boshqa toifadagi bir xil ibora haqida xabar beriladi. Moderator belgilari filtrni avtomatik o‘zgartirmaydi.

## 5. Yo‘nalishlar va tarqatish

**R14.** Yo‘nalish guruhining identifikatori ikki tomonlama hudud juftligi: Toshkent ↔ Samarqand. Teskari tartib alohida yo‘nalish yaratmaydi. Har yo‘nalishga bitta amaldagi haydovchilar guruhi biriktiriladi. Guruh yaratish Telegram ichida avtomatlashtirilishi talab qilinmagan; boshqaruv mavjud guruhni ulaydi.

«Yo‘nalish qo‘shish»: ikki hududni tanlash → mavjudlikni tekshirish → natija guruhini ulash → botning yozish huquqini tekshirish → saqlash. Dublikat bo‘lsa mavjud yo‘nalish va guruhi ko‘rsatiladi. Nom emas, kanonik hudud ID’lari ishlatiladi; nomning lotin/kirill varianti yangi yo‘nalish yaratmaydi.

**R15.** So‘rovning haqiqiy safar yo‘nalishi ma’lum bo‘lsa alohida saqlanadi: Toshkent → Samarqand va Samarqand → Toshkent turli safarlar, lekin bitta yo‘nalish guruhiga boradi.

| Xabar va kontekst | Natija |
|---|---|
| Toshkent–Samarqand manbasida «Samarqandga 2 kishi» | Toshkent → Samarqand; guruh kontekstidan olingan qism qayd etiladi |
| Shu manbada «Toshkentga mashina kerak» | Samarqand → Toshkent |
| Shu manbada «2 kishi bor, mashina kerak» | Toshkent ↔ Samarqand guruhiga; jo‘nash tomoni noma’lum qoladi |
| Shu manbada «Buxorodan Toshkentga mashina kerak» | Aniq matn ustun: Buxoro ↔ Toshkent guruhi yoki zaxira |
| Umumiy manbada «mashina kerak», kontekst yo‘q | Mijoz niyati aniq bo‘lsa zaxira; niyat ham noaniq bo‘lsa review |

**R16.** Tuman/shahar tegishli yuqori hududga mos keladi. Masalan, Urgut → Toshkent Samarqand ↔ Toshkent yo‘nalishiga ham mos. Xabarda aynan Urgut saqlanadi. Bir nechta konfiguratsiya mos bo‘lsa, barcha mos yo‘nalish guruhlari tanlanadi; bir Telegram guruhiga bir so‘rov ikki marta rejalashtirilmaydi. Hudud iyerarxiyasi ma’lumotlari test qilinadi.

**R17.** Barcha mijoz so‘rovlarini oladigan umumiy guruh yo‘q. Mos guruh bo‘lmagan so‘rov bitta sozlangan zaxira guruhiga tushadi. Yo‘nalish bor, lekin botning yozish huquqi buzilgan bo‘lsa bu «mos guruh yo‘q» emas: o‘z navbatida kutadi.

Texnik loyiha: boshlang‘ich sozlashda zaxira guruhi tekshiriladi. Yetishmagan yoki buzilgan konfiguratsiya tufayli so‘rov tashlab yuborilmaydi — saqlanadi va sozlash xatosi Super Adminga ko‘rsatiladi.

**R18.** Yo‘nalish ilk bor qo‘shilganda undan keyingi yangi so‘rovlar unga boradi. Zaxiraga oldin chiqarilgan e’lonlar ko‘chirilmaydi. Texnik loyiha: hali zaxira navbatida turgan avvalgi so‘rovlar ham yaratilgan paytdagi marshrutini saqlaydi; tarixiy qayta tarqatish ishlamaydi.

**R19.** Mavjud yo‘nalishning guruhi almashtirilsa: yangi va hali yuborilmagan so‘rovlar yangi guruhga yo‘naltiriladi; eski guruhga yetkazilgan e’lonlar qayta chiqarilmaydi. Yangi guruh huquqi tekshirilmasdan almashtirish faollashmaydi. Ishlayotgan yuborishlar bilan poyga holati yetkazish yozuvi/version orqali boshqariladi; noaniq natijali yuborish oddiy «yuborilmagan» deb ko‘chirilmaydi.

**R20.** Bitta matnda mustaqil bir nechta safar bo‘lsa, alohida so‘rov qismlari yaratiladi. Masalan, «Toshkentdan Samarqandga 2 kishi, Buxoroga 1 kishi» ikkita so‘rov. Har qism o‘z marshruti, soni, dublikati va yetkazilishiga ega; asl matn umumiy bog‘lanish bilan o‘zgarishsiz saqlanadi. Ishonchli ajratib bo‘lmasa `UNCERTAIN`.

## 6. Dublikatlar

**R21.** Bir mijozning bir xil so‘rovi birinchi xabar vaqtidan boshlab **30 daqiqa** ichida bitta so‘rovga birlashtiriladi. Takror kelishi muddatni qaytadan boshlamaydi. Texnik chegara: `[birinchi vaqt, birinchi vaqt + 30 daqiqa)`; aynan chegara va undan keyingi yangi xabar yangi so‘rov hisoblanadi.

Mijozning ishonchli Telegram user ID’si, haqiqiy safar yo‘nalishi, safar vaqti va mazmun/matn o‘xshashligi birga baholanadi. Turli odamlar, boshqa yo‘nalish/safar vaqti alohida. Guruh juftligi ikki tomonlama bo‘lishi qarama-qarshi safarlarni avtomatik birlashtirishga sabab bo‘lmaydi.

Shaxsni ishonchli aniqlab bo‘lmasa, matnning o‘zi asosida birlashtirilmaydi. Forward yuborgan odam bilan asl mijoz bir shaxs deb olinmaydi; anonim/sender-chat ma’lumoti user ID o‘rniga uydirilmaydi.

Dublikatda yangi e’lon yaratilmaydi; mavjud so‘rovga barcha manba guruh/xabar bog‘lanishlari va mavjud havolalar qo‘shiladi. Turli manbalardan takror kelish yetkazilgan e’lonni avtomatik tahrirlamaydi.

**R22.** Transport takrori `(account, chat, message, revision/event)` bo‘yicha alohida idempotent nazorat qilinadi. Bir xil Telegram hodisasi 30 daqiqadan keyin qayta yetib kelishi yangi mijoz so‘rovi emas. Eski xabarning tahriri ham yangi yuborilgan xabar sifatida muddatni yangilamaydi.

## 7. Tahrir, bekor qilish va o‘chirish

**R23.** Mijoz/noaniq so‘rov uchun tizim haqiqatan olgan tahrirlar ketma-ketligi saqlanadi; olinmagan tarix uydirilmaydi. Telegram uzilish vaqtida barcha oraliq tahrirlarni qaytarmasa, faqat tiklangan holat va cheklov qayd etiladi.

**R24.** Mijoz so‘rovi bo‘lib qolgan mazmunli tahrirda eski yetkazilgan e’lon tahrirlanmaydi; unga bog‘langan alohida yangilanish yuboriladi. Tezkor tahrirlar 60 soniyalik oynada jamlanadi. Yangilanish faqat dastlab shu e’lonni olgan guruhlarga yuboriladi; yangi yo‘nalishga tarixiy e’lon sifatida ko‘paytirilmaydi. Hali yuborilmagan nusxa texnik loyiha sifatida eng so‘nggi matn va mos marshrut bilan yangilanadi.

**R25.** «Mashina topdim», «Kerak emas» kabi yakunlangan ehtiyoj xabari mijoz e’loni emas, chiqarilmaydi. Asl so‘rov shunday tahrirlansa, hali yuborilmagan e’lonlari bekor qilinadi. Yetkazilganlari qoladi; bekor qilish bildirishnomasi yuborilmaydi. Ayrim guruhlarga yetgan bo‘lsa, faqat qolgan yuborishlar bekor qilinadi.

Yangi mustaqil «topdim» xabaridan boshqa eski so‘rovni avtomatik topib bekor qilish funksiyasi tasdiqlanmagan. Aniq bog‘liq tahrir bilan yangi alohida xabar farqlanadi. So‘rov boshqa non-request toifasiga aylansa ham yangi mijoz e’loni chiqarilmaydi; v1’da non-request o‘zgarishlarining bildirishnomalari o‘chirilgan.

**R26.** Oldin non-request bo‘lgan xabar yangi tahririda mijoz so‘roviga aylansa, tahrirning to‘liq matni mavjud bo‘lganda qayta tasniflanib so‘rov yaratiladi. Eski rad etilgan matnni tiklash uchun tarix skaneri ishlatilmaydi.

**R27.** Manba xabari o‘chirilishi aniqlansa, hodisa qayd etiladi. So‘rovning barcha manba nusxalari o‘chirilgan bo‘lsa, hali yuborilmagan e’lonlar navbatdan olinadi. Haydovchilar guruhiga yetkazilgan e’lon saqlanadi.

«Mijozni oldim», «Qaytarish», haydovchining mijozni egallashi va 2 soatlik bloklash funksiyalari yo‘q. Mijoz so‘rovlari yoki e’lonlar yoshi sabab avtomatik tugatilmaydi/arxivlanmaydi.

## 8. Yuborish formati va ishonchlilik

**R28.** E’londa mavjud yo‘nalish, mijozning username yoki ishonchli profil bog‘lanishi, mavjud son/vaqt, asl matn, manba nomi va haqiqiy xabar havolasi ko‘rsatiladi. Profilni ochish yoki private manba havolasidan foydalanish cheklangan bo‘lishi mumkin. Mavjud bo‘lmagan kontakt/havola yaratilmaydi.

Oddiy namunaviy shakl: «Yangi mijoz» → yo‘nalish → mavjud mijoz/son/vaqt → «Asl xabar» → manba. Yo‘nalish faqat guruh kontekstidan olingan bo‘lsa bu tizimda izohlanadi; matnda noma’lum tomon aniq deb yozilmaydi.

Uzun e’lon Telegram matn limitidan oshsa, asl matnni kesmasdan ketma-ket qismlarga bo‘linadi. HTML/Markdown belgilar xavfsiz chiqariladi. Har qismning yuborilish holati saqlanadi; qisman yetkazilish to‘liq muvaffaqiyat deb belgilanmaydi.

**R29.** Imkon bo‘lishi bilan yuboriladi; rejalashtirilgan sun’iy kechikish yo‘q. Har guruh va butun bot uchun alohida tezlik nazorati, bardoshli navbat va adolatli rejalashtirish bo‘ladi. Bir guruhdagi cheklov boshqa guruhni to‘xtatmaydi; bot miqyosidagi cheklov esa tegishli barcha yuborishga taalluqli.

**R30.** Telegram limitlari chetlab o‘tilmaydi. Rasmiy FAQ bitta guruh uchun daqiqasiga 20 ta xabar va boshqa yuborish cheklovlarini ko‘rsatadi; qaytarilgan kutish ko‘rsatmalari hisobga olinadi. Limitlar sozlanadigan bo‘ladi, PoC’da kuzatilgan qiymatlar alohida qayd etiladi. [Telegram FAQ](https://core.telegram.org/bots/faq#my-bot-is-hitting-limits-how-do-i-avoid-this)

75% — oldingi PoC kelishuvidagi boshlang‘ich ehtiyot chegarasi; har guruh va bot bo‘yicha alohida o‘lchanadigan cheklovlarga nisbatan baholanadi. Guruh/sekund va bot/sekund qiymatlarini birliklarini moslashtirmasdan bitta songa qo‘shish mumkin emas. Tahrir bildirishnomalari, bo‘lingan xabar qismlari va keskin oqim umumiy yukda hisoblanadi. Chegara trafik yo‘qligida xabarni ushlab turish talabi emas.

**R31.** Guruhga yozish huquqi yo‘qolsa, uning navbati saqlanadi, Super Adminlar ogohlantiriladi; zaxiraga o‘tkazilmaydi. Huquq tiklanganda davom etadi. Zaxira guruhining o‘zi ham xuddi shu limit/huquq nazoratiga ega. Navbat uzunligi, eng eski xabar yoshi va kechikish Mini App’da ko‘rinadi.

**R32. Texnik loyiha.** Bot javobi noaniq bo‘lsa (masalan, yuborilgan bo‘lishi mumkin, ammo javob yo‘q), natija `UNKNOWN` sifatida saqlanadi va Super Adminga ko‘rsatiladi. Ko‘r-ko‘rona qayta yuborib dublikat yaratish yoki `SENT` deb yashirish mumkin emas. Telegram tashqi yetkazilishiga mutlaq exactly-once va’da berilmaydi; aniqlashtirish/retry yo‘li PoC natijasi bilan rasmiylashtiriladi. Aniq rad etilgan retryable xatolar kechiktirilgan qayta urinishga kiradi.

## 9. Noaniq xabarlar va ma’lumot saqlash

**R33.** `UNCERTAIN` admin ko‘rib chiqquncha saqlanadi, avtomatik o‘chirilmaydi. Kelgan vaqt, kutish muddati, asl matn, manba va mavjud kontekst ko‘rinadi. Moderator belgi/izoh qo‘yishi mumkin, lekin yakuniy tasdiq berolmaydi.

**R34.** Admin/Super Admin «Mijoz» desa, yo‘nalish va dublikat tekshiruvlari orqali odatiy yuborish jarayoniga kiradi. To‘g‘ridan-to‘g‘ri nazoratsiz Bot API chaqiruvi emas. «Mijoz emas» desa, matn tizimdan o‘chiriladi. Bir necha admin parallel bossa, faqat bitta amaldagi revision uchun bitta yakuniy qaror ishlaydi; eski ekran yangi tahrirni bilmasdan tasdiqlamaydi.

**R35.** Mijoz so‘rovlari, ularning manba bog‘lanishlari va zarur tarixi saqlanadi. Avtomatik mahsulot TTL’i yo‘q. Noaniq xabarlar qarorgacha istisno sifatida saqlanadi.

Rad etilgan haydovchi/reklama/spam/oddiy suhbat matni qayta ishlash tugashi bilan o‘chiriladi; vaqtinchalik nusxa ko‘pi bilan **5 daqiqa** ichida yo‘qoladi. Texnik o‘lchov boshlanishi — terminal non-request qarori vaqti; hali qayta ishlanmagan kiruvchi xabarni 5 daqiqa bo‘ldi deb yo‘qotish mumkin emas.

Log, trace, DLQ, Redis, broker payload, zaxira nusxa va TDLib lokal xabar keshida yashirin doimiy matn nusxasi qolmasligi tekshiriladi. Faqat kategoriyalar bo‘yicha matnsiz agregatlar va zarur minimal texnik qaydlar qolishi mumkin; matn/telefonni auditga ko‘chirish o‘chirish hisoblanmaydi.

Texnik loyiha: vaqtinchalik matnlar doimiy mijoz omboridan ajratiladi; brokerda imkon qadar matn o‘rniga hodisa/reference tashiladi. Terminal qarordan keyin vaqtinchalik matn nusxalari tozalanadi. Aniq storage, WAL/backup va TDLib kesh yechimi **G04 sinov darvozasi** orqali tekshiriladi. Bu tekshiruvsiz 5 daqiqalik talab bajarildi deyilmaydi.

Oldingi «barcha xom xabarlar va barcha editlarni uzoq saqlash» talabi shu band bilan cheklanadi. Rad etilganlarni keyinchalik tarixiy ko‘rish/o‘rganish bo‘lmaydi. Moderator feedback’i rad etilgan matnni muddatsiz saqlashga istisno emas. Mijoz tarixi va request-to-non-request hodisasi matnsiz holat bilan bog‘lanishi mumkin; keraksiz yangi matn tez o‘chiriladi.

## 10. Rollar, autentifikatsiya va ogohlantirishlar

**R36.** Tizim egasi — barqaror Telegram user ID bilan belgilangan yagona owner. Owner barcha Super Admin imkoniyatlariga ega va faqat u Super Admin qo‘shadi/olib tashlaydi. Boshqa Super Admin owner’ni almashtira, o‘chira yoki o‘z vakolatini owner darajasiga ko‘tara olmaydi.

| Amal | Owner | Super Admin | Admin | Moderator |
|---|---|---|---|---|
| Dashboard/statistika | Ha | Ha | Ha | Yo‘q |
| Xabar/review ko‘rish, belgi | Ha | Ha | Ha | Ha |
| Mijoz deb tasdiqlash yoki rad etish | Ha | Ha | Ha | Yo‘q |
| Manba guruh/monitoring boshqaruvi | Ha | Ha | Ha | Yo‘q |
| Yo‘nalish, destination va zaxira guruhi | Ha | Ha | Faqat `manage_destinations` bilan | Yo‘q |
| Userbot/session, filtr, kritik sozlamalar | Ha | Ha | Yo‘q | Yo‘q |
| Admin/Moderator tayinlash | Ha | Ha | Yo‘q | Yo‘q |
| Super Admin tayinlash/olib tashlash | Ha | Yo‘q | Yo‘q | Yo‘q |
| Tizim ogohlantirishlarini olish | Ha | Ha | Yo‘q | Yo‘q |

**R37.** `manage_destinations` faqat owner/Super Admin tomonidan tanlangan Adminlarga beriladi. Barcha huquqlar backend’da har amal uchun tekshiriladi; yashirilgan tugma xavfsizlik nazorati emas. Rol bekor bo‘lishi faol sessiyaning keyingi amallariga ham ta’sir qiladi.

**R38.** Ogohlantirishlar owner va faol Super Adminlarning shaxsiy bot chatiga yuboriladi. Admin guruhi majburiy emas. Qabul qiluvchi avval bot bilan chatni boshlashi kerak; xabar yetmasa Mini App’da ko‘rinadi. Bir muammo bo‘yicha takrorlar jamlanadi, tiklanish alohida bildiriladi. Matnda token/session va keraksiz mijoz ma’lumoti yo‘q.

**R39.** Mini App `initData` serverda Telegram algoritmi bilan tekshiriladi; autentifikatsiya uchun `initDataUnsafe`ga ishonilmaydi. Yaroqlilik va replay nazorati, HTTPS, qisqa sessiya va backend RBAC bo‘ladi. Bot tokeni va Userbot sessiyasi frontendga berilmaydi. [Telegram Mini Apps](https://core.telegram.org/bots/webapps#validating-data-received-via-the-mini-app)

## 11. Mini App sahifalari

| Sahifa | Talab |
|---|---|
| Dashboard | Guruhlar/oqim/toifalar/dublikatlar/navbat/uzilishlar va tizim holati |
| Manba guruhlar | Ulangan guruhlar, kontekst yo‘nalishi, Userbot, faol davrlar, toggle, access xatosi |
| Yo‘nalishlar | Ikki hudud, mavjudlik tekshiruvi, guruh ulash/almashtirish, huquq holati |
| Zaxira guruhi | Bitta zaxirani belgilash va holatini ko‘rish |
| Mijoz so‘rovlari | Asl matn, ajratilgan qismlar, yo‘nalish sababi, barcha manbalar va yuborilishlar |
| Noaniq xabarlar | Kutilayotganlar, kutish yoshi, moderator belgilari, vakolatli approve/reject |
| Yetkazish/navbat | Har guruh navbati, eng eski xabar, kutish/huquq/noaniq natija sababi |
| Userbot | Akkaunt/session holati, reconnect, recovery, cheklovlar; maxfiy sessiyani ko‘rsatmaslik |
| Filtr va hududlar | Versiyalar, ibora/lug‘at/hudud iyerarxiyasi, sinov natijasi va faollashtirish |
| Jamoa | Owner, Super Admin, Admin, Moderator va alohida permissionlar |
| Statistika/audit | Kun/hafta/oy, guruh/toifa, muhim boshqaruv amallari; matnsiz rad etish hisoblagichlari |

O‘chirilgan non-request matnlarini ko‘rsatadigan eski «barcha xabarlar tarixi» sahifasi bo‘lmaydi. Texnik loyiha: vaqtlar bazada UTC, interfeysda Asia/Tashkent ko‘rsatiladi.

## 12. Texnik arxitektura va ma’lumot modeli

**R40.** Java 21 LTS + Spring Boot + Spring Modulith modulli monolit. PostgreSQL — doimiy haqiqat manbasi; Redis — kesh/tezkor koordinatsiya, yagona durable ombor emas. React + TypeScript Mini App, REST/OpenAPI, Docker, Prometheus/Grafana. Maven texnik loyiha vositasi sifatida tanlanadi.

TDLight-Java — birinchi MTProto PoC nomzodi; mos OS/native kutubxonalar, litsenziya, Java mosligi va recovery amalda tekshiriladi. [TDLight-Java loyihasi](https://github.com/tdlight-team/tdlight-java). Kafka afzal boshlang‘ich broker nomzodi, RabbitMQ bilan Phase 1’da qiyoslanadi. Nomzodning mavjudligi yakuniy tasdiq emas.

Oqim: MTProto adapter → bardoshli qabul/vaqtinchalik matn → qoidaviy tahlil → route parts → dedup/request yoki review → transactional outbox → guruhlar bo‘yicha publisher → delivery/audit. Non-request terminal yo‘li matnni tozalaydi. Outbound sekinligi kiruvchi qayta ishlashni cheksiz xotira orqali bog‘lamaydi: bounded workers, bounded queues va backpressure bo‘ladi.

**R41.** Parallel qayta ishlashda keyingi hodisa tasdiqlangani oldingi saqlanmagan hodisani checkpoint ortida qoldirmaydi. Per-chat/per-account qabul ledger’i va eng katta uzluksiz tasdiqlangan **kuzatilgan hodisalar ketma-ketligi** olinadi. Telegram message ID’lari ketma-ket butun son bo‘lishi shart deb taxmin qilinmaydi; edit/delete uchun message ID high-watermarkning o‘zi yetarli emas.

TDLib update recovery holati adapter orqali boshqariladi; ilova checkpointi bilan uning holati farqlanadi. Xabar durable qabul qilinguncha qabul tasdig‘i oldinga siljimaydi. Restart/replay odatiy yo‘l sifatida test qilinadi. MTProto kutish ko‘rsatmalari buzilmaydi. [Telegram xatolar hujjati](https://core.telegram.org/api/errors)

### Taklif etilgan yozuvlar va invariantlar

| Model | Muhim tarkib/invariant |
|---|---|
| `userbot_accounts` | Maxfiy sessiyaga reference, holat; sessiya qiymati API javobida yo‘q |
| `source_groups`, `monitoring_periods` | Telegram chat ID unikal, bitta faol account, tarixiy faol vaqt oralig‘lari |
| `locations`, `location_aliases`, `routes` | Hudud iyerarxiyasi; kanonik tartiblangan ikki endpoint bo‘yicha route unique |
| `destination_groups`, `route_bindings` | Har route uchun bitta amaldagi guruh; binding version; bitta zaxira konfiguratsiyasi |
| `ingress_events`, `update_checkpoints` | Event/revision idempotency, durable holat, matnsiz minimal ledger |
| `transient_payloads` | Qayta ishlashdagi matn; terminal non-request uchun 5 daqiqalik tozalash nazorati |
| `customer_requests`, `request_parts`, `request_sources` | Mijoz, safar, original matn reference, birinchi vaqt, barcha manba bog‘lanishlari |
| `message_revisions` | Haqiqatan olingan saqlashga ruxsatli revisionlar; request/edit bog‘lanishi |
| `review_items`, `review_labels`, `review_decisions` | Kutilayotgan revision, moderator belgilari; bir revision uchun bitta yakuniy qaror |
| `outbox`, `deliveries`, `delivery_parts` | Request/revision/destination/part unikal; holat, attempt, Telegram message ID, routing version |
| `admins`, `roles`, `permissions` | Owner himoyasi; server tarafidagi vakolatlar |
| `filter_rule_versions`, `audit_events`, `aggregate_metrics` | Qoidalar va amallar tarixi, rad etilgan matnsiz statistika |

Texnik delivery holatlari: `PENDING`, `SENDING`, `SENT`, `RETRY_WAIT`, `BLOCKED_PERMISSION`, `CANCELLED`, `UNKNOWN`, `FAILED`. DB transaction/row version va unique cheklovlar parallel workerlar orasida duplicate outbox yaratishni to‘sadi. Mutlaq tashqi exactly-once o‘rniga kuzatiladigan yetkazish natijasi yuritiladi.

API kontrakt guruhlari: autentifikatsiya, manbalar/faol davrlar, yo‘nalishlar/bindinglar, zaxira, mijoz/review, queue/delivery, akkaunt holati, qoidalar, jamoa, statistika/audit. Mutatsiyalar idempotent, vakolatli va auditli; ro‘yxatlar sahifalangan. Yakuniy URL/schema Phase 2’da OpenAPI bilan yoziladi; endpoint nomlarini taxminan mahsulot talabi deb qotirish shart emas.

## 13. Yuklama va sifat mezonlari

**R42.** Synthetic backend sinovi: 200 msg/s × 30 daqiqa = 360 000 hodisa; 300 msg/s × 1 daqiqa = 18 000 hodisa. Mustaqil case’lar; burst holatida baseline 200 → 300 → 200 oqim ham o‘lchanadi. 100 ta mantiqiy chat oqimi va haqiqiy klassifikatsiya/routing/dedup/saqlash yo‘llari ishlatiladi. Telegram publisher test adapteri bilan almashtiriladi.

Qabul qilingan test hodisasi izsiz yo‘qolmaydi; mijoz/review/non-request-tozalangan kabi terminal natija hisobga olinadi. Ichki takroriy e’lon yaratish nol bo‘lishi kerak. Rejalashtirilgan retention xabar yo‘qotish deb hisoblanmaydi. 300’dan keyin navbat kamayishi kuzatiladi; tugash vaqti, CPU/RAM/disk, DB/broker yuklamasi, p50/p95/p99 alohida hisobotda beriladi.

Hozir kafolatlangan latency, drain muddati, RAM yoki vCPU soni belgilanmagan. Birinchi benchmarkdan so‘ng production resursi va aniq vaqt chegaralari belgilanadi. Yetishmovchilikni «test o‘tdi» deb yashirish mumkin emas.

**R43.** Filtr precision/recall foizi hozir o‘ylab topilmaydi. Vakolatli, vakillik qiladigan test to‘plami va barcha kategoriyalar uchun inson belgilari kerak. Avvalgi D13 saqlanadi, ammo yangi non-request retention talabini buzib real rad etilgan matnlar bazasi yig‘ilmaydi. Dastlab sun’iy/egasi alohida taqdim etgan ruxsatli misollar ishlatiladi; real benchmark to‘plami va uni saqlash istisnosi kerak bo‘lsa, egasi bilan alohida kelishiladi. Dataset ko‘rilgach aniqlik mezoni tasdiqlanadi — **G05**.

## 14. Xavfsizlik, saqlash va ishga tushirish

Token/API hash/session/OTP Git, log yoki README’ga yozilmaydi; test va production credential ajratiladi. Sessiya/backup shifrlanadi, kirish minimallashtiriladi. Qoidalar, rollar, monitoring, destination o‘zgarishi auditga tushadi. Maxfiy matnni auditga ko‘chirish retentionni chetlab o‘tish hisoblanadi.

DB/Redis/broker ochiq tashqi kirishdan himoyalanadi. Autentifikatsiya urinishlari nazorat qilinadi. Monitoringda ingress/processed rate, queue uzunligi va yoshi, filter/dedup vaqti, delivery success/failure/UNKNOWN, DB/Redis latency, reconnect, CPU/RAM/disk bo‘ladi. Metrikalar va alertlar xabar matnini saqlamaydi.

O‘zbekiston hostingini rejalash haqidagi oldingi qaror saqlanadi; provayder, yakuniy konfiguratsiya, backup interval/retention va restore RPO/RTO hali tanlanmagan. Ma’lumotni qayta ishlash, manba roziligi va production joylashtirish bo‘yicha oldingi ko‘rib chiqish talabi saqlanadi; bu hujjat huquqiy xulosa emas. PoC test infratuzilmasida; real guruh ma’lumotlarini yig‘ishdan oldin tegishli ruxsatlar tasdiqlanadi.

Batafsil chiqish mezonlari va sinovdan keyin yopiladigan masalalar [ishlab chiqish rejasida](IMPLEMENTATION_PLAN.md) va [qarorlar reyestrida](DECISIONS.md). Faqat hujjat mavjudligi production uchun tayyorlik belgisi emas.
