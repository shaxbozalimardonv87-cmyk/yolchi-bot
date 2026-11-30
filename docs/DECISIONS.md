# Yolchi Bot — qarorlar reyestri

Sana: 2026-11-07. Bog‘liq hujjatlar: [TZ](TZ.md), [sinov rejasi](IMPLEMENTATION_PLAN.md).

## 1. Manbalar va holat

Manbalar — foydalanuvchi yuborgan uchta chat matni, shu chatdagi qo‘shimcha to‘liq xabarlar, avval ko‘rib chiqilgan TZ 2.0/Claude rejasining xulosalari va undan keyingi bevosita tasdiqlar.

- 1-chat fayli: `ba6168ea-3b4d-49e5-94e4-127cff6e29e4/Pasted text.txt` — Mini App, rollar, qoidaviy filtr, avvalgi yuklama va Userbot.
- 2-chat fayli: `de8be07c-eafd-4050-8df8-8b29da19224b/Pasted text.txt` — TZ 1.0 va TZ 2.0 uchun yetishmagan tafsilotlar. Bu faylni to‘liq TZ 2.0 fayli deb ko‘rsatmaymiz.
- 3-chat fayli: `e46851f7-8b16-4c9f-ba80-7fc25d83b2e3/Pasted text.txt` — D1–D14, xususan D5, D6, D9, D10, D13, D14 qarorlari.
- Foydalanuvchining chatdagi qo‘shimchalari — D1/D2 tuzatishlari, PoC checkpoint/edit/delete/rate/retention takliflari.
- So‘nggi rejalashtirish suhbati — quyidagi o‘zgarishlarning ustuvor manbasi.

Oldingi Claude ishida tahlil va qisman yangilangan PoC reja ko‘rilgan; ishlaydigan kod yoki bajarilgan benchmark dalili yo‘q edi. Eski rejada sarlavha/scenario/approval bo‘limlari mos kelmagan. Yangi rejada eski «51 test» soni ko‘chirilmadi; barqaror test ID’lari va mezonlari qayta yozildi.

Ushbu papkadagi hujjatlar yangi Yolchi Bot loyihasiga tegishli. Kompyuterdagi boshqa taxi loyihasining kodi yoki README’si uning bajarilgan ishi sifatida olinmagan.

## 2. Eski talablarni almashtirgan qarorlar

| Qaror | Avval | Hozir tasdiqlangan | TZ |
|---|---|---|---|
| Q01 | 500 manba guruh | 100 guruhga mo‘ljallash; real kichik sinov yetarli, 100 real guruh isboti deb ko‘rsatilmaydi | R04 |
| Q02 | 500 msg/s, 1000 burst | 200 msg/s 30 daqiqa; 300 msg/s 1 daqiqa | R42 |
| Q03 | Umumiy guruh + yo‘nalishlar | Umumiy guruh yo‘q; mos yo‘nalish yoki zaxira | R17 |
| Q04 | Borish/kelish alohida route | Bitta ikki tomonlama route/guruh; safar tomoni ma’lumotda saqlanadi | R14–R15 |
| Q05 | Manzil to‘liq bo‘lmasa umumiy guruh | Avval manba konteksti; mos route bo‘lmasa zaxira | R15–R17 |
| Q06 | «Olindi» tugmasi va 2 soat | Ikkalasi ham bekor; buyurtma egallash yo‘q | R27 dan keyin |
| Q07 | Request → non-request siyosati pending | Yangi bekor matni chiqarilmaydi; aniq cancel edit PENDINGni bekor qiladi, SENT qoladi | R25 |
| Q08 | Noaniq xabar faqat review-only | Admin/Super Admin approve qilsa yuboriladi; reject qilsa o‘chiriladi | R33–R34 |
| Q09 | Xom xabarlar saqlash muddati ochiq | Non-request darhol, vaqtinchalik nusxa ≤5 daqiqa; UNCERTAIN qarorgacha | R35 |
| Q10 | Super Admin to‘liq rol boshqaruvi | Super Adminni faqat owner tayinlaydi/olib tashlaydi | R36–R37 |
| Q11 | AI v1’da yo‘q, keyingi reja noaniq | V1’da admin; keyin aynan UNCERTAIN uchun AI roadmap | 4-bo‘lim |
| Q12 | Yangi mustaqil mijoz tashkilotlari noaniq | Hozir bitta egasi va jamoasi; multi-tenant servis yo‘q | R02 |

## 3. Qo‘shimcha tasdiqlangan qoidalar

| Qaror | Mazmun | TZ |
|---|---|---|
| Q13 | Har route uchun bitta guruh; teskari nom/alias dublikat yaratmaydi | R14 |
| Q14 | Yangi route qo‘shilganda zaxiradagi eskilar ko‘chirilmaydi | R18 |
| Q15 | Mavjud guruh almashtirilsa yangi/PENDING yangi guruhga, SENT qayta emas | R19 |
| Q16 | Bitta matndagi bir nechta safar alohida so‘rovlar | R20 |
| Q17 | Dublikat oynasi birinchi so‘rovdan 30 daqiqa; takror oynani uzaytirmaydi | R21–R22 |
| Q18 | Telegram cheklovida guruh navbati saqlanadi; boshqalar davom etadi | R29–R31 |
| Q19 | Yozish huquqi yo‘qolsa queue + Super Admin alert; zaxiraga o‘tmaydi | R31 |
| Q20 | UNCERTAIN qarorgacha avtomatik o‘chmaydi, vaqt/kutish ko‘rinadi | R33 |
| Q21 | Monitoring OFF/ON oralig‘i yig‘ilmaydi; texnik uzilish boshqacha | R07–R08 |
| Q22 | OFF oldidan outbound navbatda bo‘lganlar yuborilaveradi | R07 |
| Q23 | Tizim ogohlantirishlari barcha faol Super Adminlarga shaxsiy bot chatida | R38 |
| Q24 | Moderator faqat belgi; Admin/Super Admin approve/reject | R34–R37 |
| Q25 | Yo‘nalishlar boshqaruvi Super Admin va alohida permissionli Admin | R37 |
| Q26 | Media caption ham v1’dan tashqarida; reply konteksti DB-only | R10–R12 |
| Q27 | Tuman tegishli viloyat route’iga ham mos; aniq tuman saqlanadi | R16 |
| Q28 | Oddiy mijoz editlari 60s jamlanadi, asl yetkazilgan guruhlarga alohida update | R23–R24 |
| Q29 | Asl matn kesilmaydi; uzun e’lon qismlarga bo‘linadi | R28 |
| Q30 | Mijoz so‘rovlari yoshiga qarab auto-expiry/archive qilinmaydi | R27 dan keyin |

## 4. Keyinchalik: faqat noaniq xabarlar uchun AI

**Tasdiqlangan yo‘nalish:** qoidalar ajrata olmagan xabarlar uchun keyinchalik AI qo‘shish. Hozir faqat admin tekshiruvi; barcha kiruvchi xabarlarni AI’ga yuborish yo‘q.

Keyingi AI fazasida hal qilinadi: model/provayder, lokal yoki tashqi ishlash, ma’lumotdan foydalanish shartlari, rozilik, narx/limit, sifat mezoni, xato/noaniq javobda admin fallback va AI’ning avtomatik yuborish vakolati. Inson belgilari avtomatik model o‘qitishga ruxsat degani emas. Rad etilgan matnlarni 5 daqiqada o‘chirish qoidasi kelajakdagi AI uchun hozirdan bekor qilinmaydi.

AI xatosiz deb qaralmaydi. Ishga tushirishdan oldin ruxsatli test to‘plamida baholanadi; qoidaviy asosiy oqim AI tezligiga bog‘lanmaydi.

## 5. Sinovdan keyin yopiladigan masalalar

Quyidagilarni foydalanuvchi tomonidan tasdiqlangan natija deb ko‘rsatish mumkin emas. Ular dastlabki PoC yoki keyingi fazaning tekshiruv darvozalaridir.

| ID | Masala | Qachon/yopish dalili | Hozirgi holat |
|---|---|---|---|
| G01 | Kod yozishga ruxsat | Egasi Phase 1 yoki kod boshlashni aniq tasdiqlaydi | TASDIQLANGAN: 2026-11-07, Phase 1 |
| G02 | Test akkaunti, credential, owner ID va guruhlar | Xavfsiz konfiguratsiya, ruxsatli test yuzalari | HALI TAYYOR EMAS; foydalanuvchi lokal testlarni tanladi |
| G03 | TDLight-Java va broker tanlovi | A–E hisobotlari; Kafka/RabbitMQ qiyosi, versiyalar/litsenziya | SINOVDAN KEYIN |
| G04 | 5 daqiqada barcha non-request matn nusxalarini yo‘qotish | Broker/cache/TDLib/WAL/backup bo‘yicha C08/C10 dalili | QISMAN: avtomatik non-request SQL’ga kiritilmaydi; kechki review reject va TDLib/backup ochiq |
| G05 | Filtr sifat foizlari va benchmark korpusi | Ruxsatli dataset; precision/recall mezonlari egasi bilan kelishiladi | MA’LUMOTDAN KEYIN |
| G06 | Latency/drain mezoni va server resursi | E natijalari; CPU/RAM/disk, barqaror queue, ishlatilgan muhit | O‘LCHOVDAN KEYIN |
| G07 | Production hosting, retention/backup va ruxsatlar | Oldingi D12 bo‘yicha ko‘rib chiqish, provider/RPO/RTO/restore rejasi | PRODUCTIONDAN OLDIN |
| G08 | Noaniq tashqi send natijasini yarashtirish | D04; operator tekshiruv/retry tartibi, duplicate xavfi dalili | TARQATISHDAN OLDIN |

G04/G05 o‘rtasidagi muhim bog‘liqlik: o‘chiriladigan rad etilgan xabarlarning uzoq muddatli korpusini yashirin yaratib bo‘lmaydi. Dastlab sun’iy va egasi alohida bergan ruxsatli misollar bilan ishlanadi. Vakillik qiladigan real korpus uchun alohida saqlash tartibi kerak bo‘lsa, bu yangi qaror bo‘ladi. Shu aniqliksiz «filtr 99%» kabi va’da berilmaydi.

G08 uchun hozirgi texnik loyiha — `UNKNOWN`ni yashirmaslik va ko‘r-ko‘rona retry qilmaslik. Bu egasi tomonidan alohida tasdiqlangan yangi operator UI funksiyasi deb ko‘rsatilmaydi; yakuniy muomala Phase 1 natijasida rasmiylashtiriladi.

## 6. Joriy texnik loyihalash qarorlari

Quyidagilar talablarni bajarish uchun hujjat tayyorlashda tanlangan texnik izohlar; yangi biznes funksiyalari emas:

- DB’da vaqtlar UTC, interfeysda Asia/Tashkent; 30 daqiqalik oyna Telegram xabar vaqtiga bog‘langan va yarim ochiq.
- Faol monitoring vaqt oralig‘lari tarixi saqlanadi; checkpoint message ID bo‘yicha oddiy maximum emas.
- Bir route uchun tartiblangan hudud ID juftligi unikal; request yo‘nalishi undan alohida.
- Multi-destination qisman yuborishda har delivery/qism alohida holatga ega.
- Ilk route qo‘shilishi tarixiy zaxira navbatini ko‘chirmaydi; mavjud binding almashtirish esa PENDINGni ko‘chiradi.
- Admin qarori revision va row-version bilan himoyalanadi; idempotent approve bir marta ishlaydi.
- Terminal non-request qarori retention soatini boshlaydi; hali qayta ishlanmagan eventlar yo‘qotilmaydi.
- Ma’lumot modeli TZ’da, amaldagi SQL migratsiyalar `db/bot`da, endpoint kontrakti `openapi.json`da.

## 7. Implementatsiya holati

Phase 1 lokal PoC kodi, Maven/Docker konfiguratsiyasi, synthetic DB migratsiyalari, generator va testlar yozildi. Bajarilgan tekshiruvlar [PoC hisobotida](POC_REPORT.md). To‘liq ilova va Mini App kodi alohida yozilgan; lokal sinovlar `LOCAL_TEST_REPORT.md`da, production deploy hali yo‘q. Real Telegram sinovi kutmoqda; G03–G08 natijasiz yopilmaydi.

## 8. PoC retention topilmasi

Oddiy SQL o‘chirish eski WAL nusxasini yo‘qotmasligi sun’iy marker bilan aniqlandi. PoC’da aniq rad etiladigan matnni durable omborga kiritishdan oldin tashlash yo‘li qo‘llandi; brokerda matn emas, reference saqlanadi. Bu texnik amalga oshirish qarori R35 maqsadini saqlaydi. Noaniq bo‘lib saqlangan, keyin admin rad etgan matn va session/cache/backup uchun G04 ochiq qoladi.

## To‘liq ishlab chiqishga ruxsat — 2026-11-07

Foydalanuvchi: «Butun botni Mini App bilan yozib chiq». Avval kod yoziladi; funksional va yuklama sinovlari keyin. Telegram credentials/test guruhlar hali tayyor emas. Broker yakuniy tanlovi ochiq: database inbox/outbox tayanch bo‘lib qoladi, Kafka/RabbitMQ reference adapterlari tanlab ulanadi. Sintetik PoC natijalari butun bot tayyorligini isbotlamaydi.

## 2026-11-08: lokal testlar va joriy implementatsiya

Egasi barcha kodni yakunlash va Telegramdan foydalanmasdan lokal sinashni buyurdi. G01 butun ilova uchun tasdiqlangan. Broker tanlovi qaytariladigan: database inbox/outbox asosiy rejim, Kafka/RabbitMQ adapterlari mavjud. Real Telegram va yakuniy broker benchmark tanlovi G03 bo‘yicha ochiq.

G04 lokal dalili: aniq rad matni durable payloadga kirmaydi; admin rad etgan UNCERTAIN kaliti o‘chiriladi; avvalgi shifrlangan DB backup tiklanganda shu matn ochilmaydi, mijoz matni ochiladi. Bu TDLib yoki SSD/snapshot fizik o‘chirish isboti emas. G08 operator UNKNOWN yo‘li backend, UI va process-crash sinovlari bilan lokal tekshirilgan. G02/G05/G07 real kirishlar, dataset va production qarorlari kelmaguncha yopilmaydi.

V7 indekslari per-chat pending tekshiruvini boshqa guruhlar backlog’idan ajratadi. Indeksgacha uzoq diagnostik run to‘xtatilgan, yakuniy PASS sifatida hisoblanmaydi. Tuzatilgan versiya alohida to‘liq yuklama sinovidan o‘tadi.
