import {test,expect,Page} from '@playwright/test';
import {createHmac} from 'node:crypto';
const base=process.env.YOLCHI_UI_URL||'http://yolchi-app-test:8080';
function initData(userId:number){const fields=new URLSearchParams({auth_date:String(Math.floor(Date.now()/1000)),user:JSON.stringify({id:userId,first_name:'Local'})});const check=[...fields].sort(([a],[b])=>a.localeCompare(b)).map(([k,v])=>`${k}=${v}`).join('\n');const key=createHmac('sha256','WebAppData').update('LOCAL_SYNTHETIC_TEST_TOKEN').digest();fields.set('hash',createHmac('sha256',key).update(check).digest('hex'));return fields.toString();}
async function open(page:Page,user=1001){
 const data=initData(user);
 await page.route('**/*',async route=>{const url=route.request().url();if(url.startsWith(base))return route.continue();if(url.startsWith('https://telegram.org/js/telegram-web-app.js'))return route.fulfill({contentType:'application/javascript',body:`window.Telegram={WebApp:{initData:${JSON.stringify(data)},ready(){},expand(){},setHeaderColor(){},close(){}}};`});return route.abort();});
 await page.goto('/');await expect(page.getByRole('navigation')).toBeVisible();
}
test.beforeEach(async({request})=>{expect((await request.post('/__test/reset')).ok()).toBeTruthy();});
test('owner dashboard renders data from the real local API',async({page})=>{await open(page);await expect(page.getByRole('heading',{name:'Umumiy holat',exact:true})).toBeVisible();await expect(page.locator('.metric').filter({hasText:'Mijoz so‘rovlari'}).locator('strong')).toHaveText('1');await page.screenshot({path:'../reports/dashboard-desktop.png',fullPage:true});});
test('review approval creates a request and removes the review',async({page})=>{await open(page);await page.getByRole('button',{name:'Tekshirish',exact:true}).click();await expect(page.locator('.message-card')).toHaveCount(1);await page.getByRole('button',{name:'Mijoz',exact:true}).click();await expect(page.getByRole('dialog')).toHaveCount(0);await expect(page.getByText('Hozircha ma’lumot yo‘q')).toBeVisible();await page.getByRole('button',{name:'Mijoz so‘rovlari',exact:true}).click();await expect(page.locator('.message-card')).toHaveCount(2);});
test('review rejection removes the uncertain message',async({page})=>{await open(page);await page.getByRole('button',{name:'Tekshirish',exact:true}).click();await page.getByRole('button',{name:'Haydovchi',exact:true}).click();await expect(page.getByRole('dialog')).toHaveCount(0);await expect(page.getByText('Hozircha ma’lumot yo‘q')).toBeVisible();});
test('manual multipart review creates two route parts',async({page})=>{await open(page);await page.getByRole('button',{name:'Tekshirish',exact:true}).click();await page.getByRole('button',{name:'Yo‘nalishni aniqlash',exact:true}).click();await page.getByRole('button',{name:'Safarni qo‘lda aniqlashtirish'}).click();await page.getByLabel('Qayerdan',{exact:true}).selectOption('1');await page.getByLabel('Qayerga',{exact:true}).selectOption('2');await page.getByRole('button',{name:'+ Yana safar',exact:true}).click();await page.locator('.trip-fields').nth(1).getByLabel('Qayerdan',{exact:true}).selectOption('1');await page.locator('.trip-fields').nth(1).getByLabel('Qayerga',{exact:true}).selectOption('3');await page.getByRole('button',{name:'Mijoz sifatida yuborish',exact:true}).click();await page.getByRole('button',{name:'Mijoz so‘rovlari',exact:true}).click();await expect(page.locator('.message-card')).toHaveCount(3);});
test('source monitoring can be stopped and resumed',async({page})=>{await open(page);await page.getByRole('button',{name:'Manba guruhlar',exact:true}).click();await page.getByRole('button',{name:'To‘xtatish',exact:true}).click();await expect(page.getByRole('button',{name:'Yoqish',exact:true})).toBeVisible();await page.getByRole('button',{name:'Yoqish',exact:true}).click();await expect(page.getByRole('button',{name:'To‘xtatish',exact:true})).toBeVisible();});
test('adding reverse route shows existing route instead of duplicate',async({page})=>{await open(page);await page.getByRole('button',{name:'Yo‘nalishlar',exact:true}).click();await page.getByRole('button',{name:'+ Yo‘nalish qo‘shish',exact:true}).click();await page.getByLabel('Birinchi hudud').selectOption('2');await page.getByLabel('Ikkinchi hudud').selectOption('1');await page.getByLabel('Telegram guruhini tanlang').selectOption({label:'Lokal haydovchilar guruhi'});await page.getByRole('button',{name:'Tasdiqlash',exact:true}).click();await expect(page.getByRole('dialog').getByRole('alert')).toContainText('Bu yo‘nalish mavjud');});
test('request detail includes preserved original and delivery state',async({page})=>{await open(page);await page.getByRole('button',{name:'Mijoz so‘rovlari',exact:true}).click();await page.getByRole('button',{name:'Batafsil'}).click();await expect(page.getByRole('dialog')).toContainText('Toshkentdan Samarqandga 2 kishi, mashina kerak');await expect(page.getByRole('dialog')).toContainText('Navbatda');});
test('moderator can label but cannot approve or access team controls',async({page})=>{await open(page,2002);await expect(page.getByRole('heading',{name:'Tekshirish',exact:true})).toBeVisible();await expect(page.getByRole('button',{name:'Mijoz',exact:true})).toHaveCount(0);await expect(page.getByRole('button',{name:'Haydovchi',exact:true})).toHaveCount(0);await expect(page.getByRole('button',{name:'Yo‘nalishni aniqlash',exact:true})).toHaveCount(0);await expect(page.getByRole('button',{name:'Jamoa',exact:true})).toHaveCount(0);await page.getByLabel('Moderator belgisi').selectOption('CUSTOMER');await expect(page.getByText('Belgilar: CUSTOMER')).toBeVisible();});
test('admin without destination grant cannot create routes',async({page})=>{await open(page,2001);await page.getByRole('button',{name:'Yo‘nalishlar',exact:true}).click();await expect(page.getByRole('button',{name:'+ Yo‘nalish qo‘shish',exact:true})).toHaveCount(0);});
test('owner can add admin and revoke access',async({page})=>{await open(page);await page.getByRole('button',{name:'Jamoa',exact:true}).click();await page.getByRole('button',{name:'+ Jamoaga qo‘shish',exact:true}).click();await expect(page.getByRole('link',{name:'Odamni Telegram’da tanlash'})).toHaveAttribute('href','https://t.me/YolchiLocalBot?start=pick_person');await page.getByLabel('Jamoa a’zosini tanlang').selectOption({label:'Sinov Admin · @sinov_admin'});await page.getByLabel('Rol',{exact:true}).selectOption('ADMIN');await page.getByRole('button',{name:'Tasdiqlash',exact:true}).click();await expect(page.getByRole('row').filter({hasText:'Sinov Admin'})).toBeVisible();await page.getByRole('row').filter({hasText:'Sinov Admin'}).getByRole('button',{name:'Tahrir'}).click();await page.getByLabel('Faol kirish').uncheck();await page.getByRole('button',{name:'Tasdiqlash',exact:true}).click();await expect(page.getByRole('row').filter({hasText:'Sinov Admin'})).toContainText('Yo‘q');});
test('mobile layout fits viewport and navigation works',async({page})=>{await page.setViewportSize({width:390,height:844});await open(page);await expect(page.getByRole('heading',{name:'Umumiy holat',exact:true})).toBeVisible();expect(await page.evaluate(()=>document.documentElement.scrollWidth)).toBeLessThanOrEqual(390);await page.screenshot({path:'../reports/dashboard-mobile.png',fullPage:true});await page.getByRole('button',{name:'Tekshirish',exact:true}).click();await expect(page.getByRole('button',{name:'Mijoz',exact:true})).toBeVisible();await expect(page.getByRole('button',{name:'Haydovchi',exact:true})).toBeVisible();expect(await page.evaluate(()=>document.documentElement.scrollWidth)).toBeLessThanOrEqual(390);await page.getByRole('button',{name:'Yo‘nalishni aniqlash',exact:true}).click();await expect(page.getByRole('dialog')).toBeVisible();});
test('tampered initData is rejected without rendering protected data',async({page})=>{await page.route('**/*',route=>route.request().url().startsWith(base)?route.continue():route.request().url().startsWith('https://telegram.org/')?route.fulfill({contentType:'application/javascript',body:'window.Telegram={WebApp:{initData:"auth_date=1&user=%7B%22id%22%3A1001%7D&hash=bad",ready(){},expand(){}}}'}):route.abort());await page.goto('/');await expect(page.locator('.login-message')).toContainText('noto‘g‘ri');await expect(page.getByRole('navigation')).toHaveCount(0);});
test('dialog supports keyboard focus and Escape',async({page})=>{await open(page);await page.getByRole('button',{name:'Tekshirish',exact:true}).click();await page.getByRole('button',{name:'Yo‘nalishni aniqlash',exact:true}).click();await expect(page.getByLabel('Kerak bo‘lsa yo‘nalish konteksti')).toBeFocused();await page.keyboard.press('Escape');await expect(page.getByRole('dialog')).toHaveCount(0);await expect(page.getByRole('button',{name:'Yo‘nalishni aniqlash',exact:true})).toBeFocused();});
test('admin adds a single filter and keeps the previous phrases', async ({page}) => {
  await open(page, 2001);
  await page.getByRole('button', {name:'Filtr qoidalari'}).click();
  await page.getByRole('button', {name:'+ Ibora qo‘shish'}).click();
  await page.getByLabel('Mijoz iboralari').fill('menga ulov lozim');
  await page.getByRole('button', {name:'Tasdiqlash'}).click();
  await expect(page.getByRole('status')).toContainText('1 ta yangi ibora qo‘shildi');
  await page.getByRole('row', {name:/Iboralar yangilandi/}).getByRole('button', {name:'Iboralarni ko‘rish'}).click();
  await expect(page.getByRole('dialog')).toContainText('menga ulov lozim');
  await expect(page.getByRole('dialog')).toContainText('mashina kerak');
});

test('source list shows all unregistered groups before typing and search remains optional', async ({page}) => {
  await open(page);
  await page.getByRole('button', {name:'Manba guruhlar',exact:true}).click();
  await page.getByRole('button', {name:'+ Manba qo‘shish'}).click();
  const source = page.getByRole('dialog');
  const groups = source.getByLabel('Telegram guruhini tanlang');
  await expect(groups.getByRole('option')).toHaveCount(3);
  await expect(groups).toContainText('Lokal yangi manba');
  await expect(groups).toContainText('Lokal haydovchilar guruhi');
  await expect(groups).not.toContainText('Lokal manba guruhi');
  await source.getByRole('searchbox', {name:'Guruh nomi yoki @username'}).fill('manba');
  await expect(groups).toContainText('Lokal yangi manba');
  await expect(groups).not.toContainText('Lokal manba guruhi');
  await expect(groups.getByRole('option')).toHaveCount(2);
  await source.getByRole('searchbox', {name:'Guruh nomi yoki @username'}).fill('');
  await expect(groups.getByRole('option')).toHaveCount(3);
  await groups.selectOption({label:'Lokal yangi manba'});
  await source.getByRole('button', {name:'Ro‘yxatni yangilash'}).click();
  await expect(groups).toHaveValue('-1004');
  await source.getByRole('button', {name:'Tasdiqlash',exact:true}).click();
  await expect(page.getByRole('row').filter({hasText:'Lokal yangi manba'})).toBeVisible();
  await page.getByRole('button', {name:'Yo‘nalishlar',exact:true}).click();
  await page.getByRole('button', {name:'+ Yo‘nalish qo‘shish'}).click();
  await page.getByLabel('Birinchi hudud').selectOption('1');
  await page.getByLabel('Ikkinchi hudud').selectOption('3');
  await page.getByLabel('Telegram guruhini tanlang').selectOption({label:'Botga ulangan guruh (Telegram’da tanlangan)'});
  await page.getByRole('button', {name:'Tasdiqlash',exact:true}).click();
  await expect(page.getByRole('row').filter({hasText:'Lokal haydovchilar guruhi'})).toBeVisible();
});

test('source list loads without typing on a phone', async ({page}) => {
  await page.setViewportSize({width:360,height:800});
  await open(page);
  await page.getByRole('button', {name:'Manba guruhlar',exact:true}).click();
  await page.getByRole('button', {name:'+ Manba qo‘shish'}).click();
  const dialog = page.getByRole('dialog');
  const groups = dialog.getByLabel('Telegram guruhini tanlang');
  await expect(groups).toContainText('Lokal yangi manba');
  await expect(dialog.getByRole('searchbox')).toBeEmpty();
  await expect(groups).not.toContainText('Avval guruh nomini yozing');
  await groups.selectOption({label:'Lokal yangi manba'});
  await dialog.getByRole('button', {name:'Ro‘yxatni yangilash'}).click();
  await expect(groups).toHaveValue('-1004');
  expect(await dialog.evaluate(el => el.scrollWidth - el.clientWidth)).toBeLessThanOrEqual(1);
});


test('editing a saved source keeps its group name and only changes the context', async ({page}) => {
  await open(page);
  await page.getByRole('button', {name:'Manba guruhlar', exact:true}).click();
  await page.getByRole('row', {name:/Toshkent–Samarqand mijozlari/}).getByRole('button', {name:'Tahrir'}).click();
  const dialog = page.getByRole('dialog');
  await expect(dialog).toContainText('Toshkent–Samarqand mijozlari');
  await expect(dialog.getByRole('textbox')).toHaveCount(0);
  await expect(dialog.getByLabel('Guruhning kontekst yo‘nalishi')).toHaveValue('1');
  await dialog.getByLabel('Guruhning kontekst yo‘nalishi').selectOption('');
  await dialog.getByRole('button', {name:'Tasdiqlash'}).click();
  await expect(dialog).toHaveCount(0);
  await expect(page.getByRole('button', {name:'To‘xtatish'})).toBeVisible();
});


test('queue and history use names and Uzbek labels, and active alerts link to their section', async ({page}) => {
  await open(page);
  await page.getByRole('button', {name:'Yuborish navbati'}).click();
  const queue = page.getByRole('table');
  await expect(queue).toContainText('Toshkent ↔ Samarqand');
  await expect(queue).toContainText('Mijoz so‘rovi');
  await expect(queue).not.toContainText('-9001');
  await page.getByRole('button', {name:'Ogohlantirishlar', exact:true}).click();
  await page.getByRole('button', {name:'Sozlamalarga o‘tish'}).click();
  await expect(page.getByRole('heading', {name:'Sozlamalar'})).toBeVisible();
  await page.getByRole('button', {name:'Hududlar', exact:true}).click();
  await page.getByRole('button', {name:'+ Hudud qo‘shish'}).click();
  await page.getByLabel('Hudud nomi').fill('Sinov shahri');
  await page.getByRole('button', {name:'Tasdiqlash'}).click();
  await page.getByRole('button', {name:'Amallar tarixi', exact:true}).click();
  const history = page.getByRole('table');
  await expect(history).toContainText('Egasi');
  await expect(history).toContainText('Hudud qo‘shildi');
  await expect(history).toContainText('Sinov shahri');
  await expect(history.getByRole('columnheader', {name:'Amal', exact:true})).toHaveCount(0);
});

test('ordinary admin can edit regions but sees no delete or team controls', async ({page}) => {
  await open(page, 2001);
  await expect(page.getByRole('button', {name:'Jamoa', exact:true})).toHaveCount(0);
  await page.getByRole('button', {name:'Hududlar', exact:true}).click();
  const row = page.getByRole('row', {name:/Chirchiq/});
  await expect(row.getByRole('button', {name:'O‘chirish'})).toHaveCount(0);
  await row.getByRole('button', {name:'Tahrir'}).click();
  await expect(page.getByRole('heading', {name:'Hududni tahrirlash'})).toBeVisible();
  await expect(page.getByLabel('Tegishli viloyat')).toHaveValue('1');
});

test('independent queue rows show their text and can be opened in every state', async ({page}) => {
  await open(page);
  await page.getByRole('button', {name:'Yuborish navbati'}).click();
  const table = page.getByRole('table');
  await expect(table).not.toContainText('Bog‘liq xabar tekshirilishini kutmoqda');
  await expect(table).toContainText('Kutayotgan sinov ogohlantirishi');
  await expect(page.getByRole('columnheader', {name:'Qism', exact:true})).toHaveCount(0);
  const unresolved = table.getByRole('row').filter({hasText:'Tekshiriladigan sinov ogohlantirishi'});
  await unresolved.getByRole('button', {name:'To‘liq matn'}).click();
  await expect(page.getByRole('dialog')).toContainText('Tekshiriladigan sinov ogohlantirishi');
  await expect(page.getByRole('dialog')).toContainText('Egasi');
  await expect(page.getByLabel('Tekshiruv natijasi')).toHaveCount(0);
  await page.getByRole('dialog').getByRole('button', {name:'Yopish', exact:true}).last().click();
  const pending = table.getByRole('row').filter({hasText:'Kutayotgan sinov ogohlantirishi'});
  await pending.getByRole('button', {name:'To‘liq matn'}).click();
  await expect(page.getByRole('dialog')).toContainText('Kutayotgan sinov ogohlantirishi');
});

test('ordinary admins can read the full original from a pending delivery', async ({page}) => {
  await open(page, 2001);
  await page.getByRole('button', {name:'Yuborish navbati'}).click();
  const request = page.getByRole('table').getByRole('row').filter({hasText:'Mijoz so‘rovi'});
  await expect(request.locator('.delivery-text-preview')).toContainText('Toshkentdan Samarqandga 2 kishi, mashina kerak');
  await expect(request.locator('.delivery-text-preview')).not.toContainText('tg://user?id=');
  await request.getByRole('button', {name:'To‘liq matn'}).click();
  const dialog = page.getByRole('dialog');
  await expect(dialog.getByRole('heading', {name:/Asl xabar/})).toContainText('Toshkent–Samarqand mijozlari');
  await expect(dialog).toContainText('Toshkentdan Samarqandga 2 kishi, mashina kerak');
  await expect(dialog.getByRole('heading', {name:'Yuborish matni'})).toBeVisible();
  await expect(dialog.getByRole('button', {name:'Tasdiqlash'})).toHaveCount(0);
  await expect(dialog.getByLabel('Tekshiruv natijasi')).toHaveCount(0);
});

test('admin can pick Andijon or add a province without losing the region draft', async ({page}) => {
  await open(page, 2001);
  await page.getByRole('button', {name:'Hududlar'}).click();
  await page.getByRole('button', {name:'+ Hudud qo‘shish'}).click();
  const parent = page.getByLabel('Tegishli viloyat');
  const addProvince = page.getByRole('button', {name:'Viloyat qo‘shish', exact:true});
  const [selectBox, buttonBox] = await Promise.all([parent.boundingBox(), addProvince.boundingBox()]);
  expect(buttonBox?.y).toBeCloseTo(selectBox!.y, 0);
  expect(buttonBox?.height).toBe(selectBox!.height);
  await parent.selectOption({label:'Andijon'});
  await page.getByLabel('Hudud nomi').fill('Saqlanmagan hudud');
  await addProvince.click();
  await page.getByLabel('Viloyat nomi', {exact:true}).fill('Sinov viloyati');
  await page.getByRole('button', {name:'Viloyatni saqlash'}).click();
  await expect(parent.locator('option:checked')).toHaveText('Sinov viloyati');
  await expect(page.getByLabel('Hudud nomi')).toHaveValue('Saqlanmagan hudud');
});

test('audit filters the full day automatically when both dates are the same', async ({page}) => {
  await page.clock.setFixedTime(new Date('2026-11-09T20:00:00Z'));
  await open(page);
  await page.getByRole('button', {name:'Amallar tarixi'}).click();
  const table = page.getByRole('table');
  await expect(table).toContainText('Avvalgi kun yozuvi');
  await expect(table).toContainText('Keyingi kun yozuvi');
  const filter = page.getByRole('group', {name:'Amallar tarixi filtri'});
  const start = filter.getByRole('button', {name:/^Boshlanish/});
  const end = filter.getByRole('button', {name:/^Tugash/});
  const picker = filter.getByRole('dialog');
  await expect(start).toBeVisible();
  await expect(end).toBeVisible();
  await start.click();
  await expect(picker.getByRole('button', {name:'10 Noyabr 2026'})).toBeFocused();
  await page.keyboard.press('Enter');
  await expect(picker).toHaveCount(0);
  await expect(start).toContainText('10.11.2026');
  await expect(table).toContainText('Avvalgi kun yozuvi');
  await end.click();
  await picker.getByRole('button', {name:'10 Noyabr 2026'}).click();
  await expect(picker).toHaveCount(0);
  await expect(end).toContainText('10.11.2026');
  await expect(table).not.toContainText('Avvalgi kun yozuvi');
  await expect(table).not.toContainText('Keyingi kun yozuvi');
  await expect(table).toContainText('Tanlangan kun yozuvi');
  await expect(table).toContainText('Kunning oxirgi yozuvi');
  await expect(filter.getByRole('button', {name:'Filtrlash',exact:true})).toHaveCount(0);
  await filter.getByRole('button', {name:'Tozalash'}).click();
  await expect(table).toContainText('Avvalgi kun yozuvi');
  await expect(start).toContainText('Sana tanlang');
  await expect(end).toContainText('Sana tanlang');
  await page.setViewportSize({width:360,height:800});
  await end.click();
  await expect(picker).toBeVisible();
  const popup = await picker.boundingBox();
  expect(popup!.x).toBeGreaterThanOrEqual(0);
  expect(popup!.x + popup!.width).toBeLessThanOrEqual(360);
  await page.screenshot({path:'../reports/audit-picker-mobile.png'});
  await page.keyboard.press('Escape');
  await expect(picker).toHaveCount(0);
  await expect(end).toBeFocused();
});

test('audit shortcuts populate both dates and apply immediately up to now', async ({page}) => {
  await page.clock.setFixedTime(new Date('2026-11-09T20:00:00Z'));
  await open(page);
  await page.getByRole('button', {name:'Amallar tarixi'}).click();
  const filter = page.getByRole('group', {name:'Amallar tarixi filtri'});
  const start = filter.getByRole('button', {name:/^Boshlanish/});
  const end = filter.getByRole('button', {name:/^Tugash/});
  for (const [label, from, text] of [
    ['Bugun','2026-11-10','10.11.2026'], ['Kecha','2026-11-09','09.11.2026'],
    ['Bir hafta','2026-11-03','03.11.2026'], ['Bir oy','2026-10-10','10.10.2026'],
  ]) {
    const [response] = await Promise.all([
      page.waitForResponse(res => {
        const url = new URL(res.url());
        return url.pathname === '/api/audit' && url.searchParams.get('from') === from + 'T00:00'
          && url.searchParams.get('to') === 'now';
      }),
      filter.getByRole('button', {name:label,exact:true}).click(),
    ]);
    expect(response.ok()).toBeTruthy();
    await expect(start).toContainText(text);
    await expect(end).toContainText('10.11.2026');
    await expect(filter.getByRole('button', {name:label,exact:true})).toHaveAttribute('aria-pressed', 'true');
  }
  await start.click();
  await expect(filter.getByRole('dialog').getByRole('button', {name:'10 Oktabr 2026'})).toBeFocused();
  await page.screenshot({path:'../reports/audit-picker-desktop.png'});
});

test('delivery review alert opens only matching queue rows and closes after review', async ({page}) => {
  await open(page);
  await page.getByRole('button', {name:'Ogohlantirishlar', exact:true}).click();
  await page.getByRole('button', {name:'Yuborish navbatiga o‘tish'}).click();
  await expect(page.getByText('Tekshirilishi kerak bo‘lgan xabarlar')).toBeVisible();
  const queue = page.getByRole('table');
  await expect(queue.getByRole('row')).toHaveCount(2);
  await expect(queue).toContainText('Tekshiriladigan sinov ogohlantirishi');
  await queue.getByRole('button', {name:'Yuborishni bekor qilish',exact:true}).click();
  await expect(page.getByRole('dialog')).toHaveCount(0);
  await page.getByRole('button', {name:'Ogohlantirishlar', exact:true}).click();
  await expect(page.getByText('Hal qilindi: tekshirilishi kerak bo‘lgan yuborish qolmadi.')).toBeVisible();
  await expect(page.getByRole('button', {name:'Yuborish navbatiga o‘tish'})).toHaveCount(0);
});

for (const [button, status] of [
  ['Yuborilgan', 'Yuborildi'],
  ['Qayta yuborish', 'Navbatda'],
]) {
  test('queue resolves directly with ' + button, async ({page}) => {
    await open(page);
    await page.getByRole('button', {name:'Yuborish navbati',exact:true}).click();
    const row = page.getByRole('table').getByRole('row')
      .filter({hasText:'Tekshiriladigan sinov ogohlantirishi'});
    await expect(row.getByRole('button', {name:button,exact:true})).toBeVisible();
    await row.getByRole('button', {name:button,exact:true}).click();
    await expect(page.getByRole('dialog')).toHaveCount(0);
    await expect(row).toContainText(status);
    await expect(row.getByRole('group', {name:'Yetkazish bo‘yicha qaror'})).toHaveCount(0);
  });
}

test('ordinary admin can read queue messages and has no delivery decision buttons', async ({page}) => {
  await open(page, 2001);
  await page.getByRole('button', {name:'Yuborish navbati',exact:true}).click();
  await expect(page.getByRole('button', {name:'Yuborilgan',exact:true})).toHaveCount(0);
  await expect(page.getByRole('button', {name:'Qayta yuborish',exact:true})).toHaveCount(0);
  await expect(page.getByRole('button', {name:'Yuborishni bekor qilish',exact:true})).toHaveCount(0);
  await expect(page.getByRole('button', {name:'Hammasi tekshirildi',exact:true})).toHaveCount(0);
  await expect(page.getByRole('button', {name:'To‘liq matn'}).first()).toBeVisible();
});

test('bulk queue review closes all reviewable messages in one click', async ({page}) => {
  await page.setViewportSize({width:360,height:800});
  await open(page);
  await page.getByRole('button', {name:'Yuborish navbati',exact:true}).click();
  const filters = page.getByRole('group', {name:'Yuborish navbati filtri'});
  await filters.getByRole('button', {name:'Tekshirish kerak',exact:true}).click();
  const button = filters.getByRole('button', {name:'Hammasi tekshirildi',exact:true});
  await expect(button).toBeVisible();
  const box = (await button.boundingBox())!;
  expect(box.x).toBeGreaterThanOrEqual(0);
  expect(box.x + box.width).toBeLessThanOrEqual(360);
  await button.click();
  await expect(page.getByRole('status')).toContainText('1 ta yozuv tekshirildi va yopildi');
  await expect(page.getByRole('dialog')).toHaveCount(0);
  await expect(page.getByText('Hozircha ma’lumot yo‘q')).toBeVisible();
  await filters.getByRole('button', {name:'Hammasini ko‘rish',exact:true}).click();
  const table = page.getByRole('table');
  await expect(table.getByRole('row').filter({hasText:'Tekshiriladigan sinov ogohlantirishi'})).toContainText('Tekshirildi');
  await expect(table.getByRole('row').filter({hasText:'Kutayotgan sinov ogohlantirishi'})).toContainText('Navbatda');
});

test.describe('phone layout', () => {
test.use({isMobile:true,hasTouch:true,viewport:{width:360,height:800}});
test('mobile alert and queue cards keep text and actions inside the screen', async ({page}) => {
  await open(page);
  const navigation = page.getByRole('navigation');
  await navigation.getByRole('button', {name:'Ogohlantirishlar',exact:true}).click();
  const alert = page.getByRole('table', {name:'Ogohlantirishlar'}).getByRole('row')
    .filter({hasText:'Avtomatik takrorlanmaydi.'});
  const summary = alert.locator('[data-field="summary"] .table-value');
  await expect(summary).toContainText('Yuborilgan bo‘lishi mumkin bo‘lgan xabar bor.');
  const summaryBox = (await summary.boundingBox())!;
  expect(summaryBox.width).toBeGreaterThan(285);
  expect(summaryBox.height).toBeLessThan(65);
  await page.screenshot({path:'../reports/alerts-mobile.png'});
  const reviewQueue = alert.getByRole('button', {name:'Yuborish navbatiga o‘tish'});
  const reviewQueueBox = (await reviewQueue.boundingBox())!;
  expect(reviewQueueBox.y).toBeGreaterThan(summaryBox.y + summaryBox.height);
  expect(reviewQueueBox.x + reviewQueueBox.width).toBeLessThanOrEqual(360);
  await reviewQueue.click();
  const queue = page.getByRole('table', {name:'Yuborish navbati'});
  await expect(queue).toBeVisible();
  const [menuBox, selectedTabBox] = await Promise.all([
    navigation.boundingBox(), navigation.getByRole('button', {name:'Yuborish navbati',exact:true}).boundingBox(),
  ]);
  expect(selectedTabBox!.x).toBeGreaterThanOrEqual(menuBox!.x - 1);
  expect(selectedTabBox!.x + selectedTabBox!.width).toBeLessThanOrEqual(menuBox!.x + menuBox!.width + 1);
  const check = queue.getByRole('button', {name:'Yuborilgan',exact:true});
  await expect(check).toBeVisible();
  for (const name of ['Yuborilgan', 'Qayta yuborish', 'Yuborishni bekor qilish']) {
    const button = queue.getByRole('button', {name,exact:true});
    await expect(button).toBeVisible();
    const box = (await button.boundingBox())!;
    expect(box.x).toBeGreaterThanOrEqual(0);
    expect(box.x + box.width).toBeLessThanOrEqual(360);
  }
  await queue.getByRole('button', {name:'To‘liq matn',exact:true}).tap();
  const dialog = page.getByRole('dialog');
  await expect(dialog).toContainText('Tekshiriladigan sinov ogohlantirishi');
  await dialog.getByRole('button', {name:'Yopish',exact:true}).last().click();
  await page.getByRole('button', {name:'Hammasini ko‘rish',exact:true}).click();
  const cards = page.getByRole('region', {name:'Navbat holati'});
  const filters = page.getByRole('group', {name:'Yuborish navbati filtri'});
  const needsReview = filters.getByRole('button', {name:'Tekshirish kerak',exact:true});
  await expect(queue.getByRole('row').nth(1)).toContainText('Tekshiriladigan sinov ogohlantirishi');
  await needsReview.tap();
  await expect(needsReview).toHaveAttribute('aria-pressed','true');
  await expect(queue.getByRole('row')).toHaveCount(2);
  await expect(queue).not.toContainText('Kutayotgan sinov ogohlantirishi');
  await expect(queue.getByRole('button', {name:'Yuborilgan',exact:true})).toBeVisible();
  await filters.getByRole('button', {name:'Hammasini ko‘rish',exact:true}).tap();
  await expect(cards).toContainText('Tekshirish kerak');
  await expect(cards).toContainText('Navbatda');
  const overflow = await cards.evaluate(el => el.scrollWidth - el.clientWidth);
  expect(overflow).toBeLessThanOrEqual(1);
  await expect(queue.getByText('Bog‘liq xabar tekshirilishini kutmoqda', {exact:true})).toHaveCount(0);
  await expect(queue.locator('.delivery-text-preview').first()).toBeVisible();
  expect(await page.evaluate(() => document.documentElement.scrollWidth)).toBeLessThanOrEqual(360);
  await page.screenshot({path:'../reports/queue-mobile.png'});
  await navigation.getByRole('button', {name:'Hududlar',exact:true}).click();
  const region = page.getByRole('table', {name:'Hududlar'}).getByRole('row').filter({hasText:'Andijon'}).first();
  const edit = region.getByRole('button', {name:'Tahrir',exact:true});
  const remove = region.getByRole('button', {name:'O‘chirish',exact:true});
  await expect(edit).toBeVisible();
  const [aliasesBox, editBox, removeBox] = await Promise.all([
    region.locator('[data-field="aliases"]').boundingBox(), edit.boundingBox(), remove.boundingBox(),
  ]);
  expect(editBox!.y).toBeGreaterThan(aliasesBox!.y + aliasesBox!.height);
  expect(removeBox!.y).toBeCloseTo(editBox!.y);
  await page.screenshot({path:'../reports/regions-mobile.png'});
  await edit.tap();
  await expect(page.getByRole('heading', {name:'Hududni tahrirlash'})).toBeVisible();
});
});


test('source access explains temporary failures and preserves the last cause on a phone', async ({page}) => {
  await page.setViewportSize({width:360,height:800});
  await open(page);
  let access = 'TEMPORARY';
  await page.route('**/api/sources?*', async route => {
    const response = await route.fetch();
    const body = await response.json();
    body.items = body.items.map((row:any) => ({...row,access,
      access_error_detail:'Telegram so‘rovi vaqtida javob bermadi. Qayta uriniladi.',
      access_error_at:'2026-11-16T07:00:00Z'}));
    await route.fulfill({response,json:body});
  });
  await page.getByRole('button',{name:'Manba guruhlar',exact:true}).click();
  await expect(page.locator('td[data-field="access"]')).toContainText('Vaqtinchalik ulanish xatosi');
  const cause = page.locator('td[data-field="access_error_detail"]');
  await expect(cause).toContainText('Telegram so‘rovi vaqtida javob bermadi');
  expect(await page.evaluate(()=>document.documentElement.scrollWidth)).toBeLessThanOrEqual(360);
  await page.screenshot({path:'../reports/source-access-mobile.png',fullPage:true});
  access = 'NOT_MEMBER';
  await page.getByRole('button',{name:'Yangilash',exact:true}).click();
  await expect(page.locator('td[data-field="access"]')).toContainText('Guruhga a’zo emas');
  access = 'OK';
  await page.getByRole('button',{name:'Yangilash',exact:true}).click();
  await expect(cause).toContainText('Oxirgi xato');
});


for (const [label, category, original, next] of [
  ['Mijoz','CUSTOMER_REQUEST','Toshkentdan Samarqandga 1 kishi bor iltimos boglaning 901234567','Buxorodan Toshkentga 3 kishi bor iltimos boglaning 998881234567'],
  ['Haydovchi','DRIVER_OFFER','Toshkentdan Samarqandga qatnov boshladik murojaat 901234567','Buxorodan Toshkentga qatnov boshladik murojaat 998881234567'],
  ['Reklama','ADVERTISEMENT',"⚠️ Jasurbek Guruhda yozish uchun 10 ta dost qo'shishingiz kerak", "⚠️ Alisher Guruhda yozish uchun 5 ta dost qo'shishingiz kerak"],
  ['Boshqa','OTHER',"Toshkentda ertaga yo'llar ta'mirlanishi haqida bildirishnoma", "Samarqandda ertaga yo'llar ta'mirlanishi haqida bildirishnoma"],
]) {
  test(`admin ${label} button teaches the real local classifier`, async ({page,request}) => {
    await page.setViewportSize({width:360,height:800});
    expect((await request.post('/__test/message',{data:{text:original}})).ok()).toBeTruthy();
    await open(page);
    await page.getByRole('button',{name:'Tekshirish',exact:true}).click();
    const card=page.locator('.message-card').filter({hasText:original});
    for(const name of ['Mijoz','Haydovchi','Reklama','Boshqa']) await expect(card.getByRole('button',{name,exact:true})).toBeVisible();
    expect(await page.evaluate(()=>document.documentElement.scrollWidth)).toBeLessThanOrEqual(360);
    if(label==='Reklama') await page.screenshot({path:'../reports/review-learning-mobile.png',fullPage:true});
    await card.getByRole('button',{name:label,exact:true}).click();
    await expect(card).toHaveCount(0);
    const response=await request.post('/__test/message',{data:{text:next}});
    expect(response.ok()).toBeTruthy();
    const result=await response.json();
    expect(result.category).toBe(category);
    expect(result.examples).toBe(1);
    expect(result.pending).toBe(1); // Only the unrelated fixture review remains.
  });
}


test('review explains why an unclear passenger message needs a decision on a phone', async ({page,request}) => {
  await page.setViewportSize({width:360,height:800});
  expect((await request.post('/__test/message',{data:{text:'Urgutga odam bor?'}})).ok()).toBeTruthy();
  await open(page);
  await page.getByRole('button',{name:'Tekshirish',exact:true}).click();
  const card=page.locator('.message-card').filter({hasText:'Urgutga odam bor?'});
  await expect(card).toContainText('Tekshiruv sababi: Admin tekshiruvi kerak');
  expect(await page.evaluate(()=>document.documentElement.scrollWidth)).toBeLessThanOrEqual(360);
});


test('filter quality separates reviewed uncertainty from wrong automatic customers on a phone', async ({page,request}) => {
  await page.setViewportSize({width:360,height:800});
  await open(page);
  const quality=page.getByRole('region',{name:'Filtr sifati'});
  await expect(quality).toContainText('admin baholari');
  await page.getByRole('button',{name:'Tekshirish',exact:true}).click();
  await page.getByRole('button',{name:'Mijoz',exact:true}).click();
  await page.getByRole('button',{name:'Umumiy holat',exact:true}).click();
  await expect(quality.locator('.feedback-metric').filter({hasText:'Admin baholagan'}).locator('strong')).toHaveText('1');
  await expect(quality.locator('.feedback-metric').filter({hasText:'Avtomatik mijoz xatosi'}).locator('strong')).toHaveText('0');
  await expect(quality).toContainText('Noaniqdan mijoz deb tasdiqlangan');
  expect(await page.evaluate(()=>document.documentElement.scrollWidth)).toBeLessThanOrEqual(360);
  await page.screenshot({path:'../reports/filter-quality-mobile.png',fullPage:true});
});

test('admin can correct an automatically accepted request and see its error in statistics', async ({page}) => {
  await open(page);
  await page.getByRole('button',{name:'Mijoz so‘rovlari',exact:true}).click();
  await page.getByRole('button',{name:'Batafsil'}).click();
  const dialog=page.getByRole('dialog');
  await dialog.getByText('Tasnifni tuzatish',{exact:true}).click();
  await dialog.getByRole('button',{name:'Haydovchi',exact:true}).click();
  await expect(dialog).toHaveCount(0);
  await page.getByRole('button',{name:'Umumiy holat',exact:true}).click();
  const quality=page.getByRole('region',{name:'Filtr sifati'});
  await expect(quality.locator('.feedback-metric').filter({hasText:'Avtomatik mijoz xatosi'}).locator('strong')).toHaveText('1');
  await expect(quality.locator('.feedback-metric').filter({hasText:'Haydovchi deb belgilangan'}).locator('strong')).toHaveText('1');
});

test('same sender short conversation updates the request shown in the Mini App', async ({page,request}) => {
  const first=await request.post('/__test/message',{data:{text:'Chilonzordan Jartepaga mashina kerak',sender:777}});
  expect(first.ok()).toBeTruthy();
  const before=await first.json();
  const second=await request.post('/__test/message',{data:{text:'2 kishimiz',sender:777}});
  expect(second.ok()).toBeTruthy();
  const count=await second.json();expect(count.category).toBe('CUSTOMER_REQUEST');expect(count.requests).toBe(before.requests);
  const third=await request.post('/__test/message',{data:{text:'hozir',sender:777}});
  expect(third.ok()).toBeTruthy();
  expect((await third.json()).requests).toBe(before.requests);
  await open(page);
  await page.getByRole('button',{name:'Mijoz so‘rovlari',exact:true}).click();
  await expect(page.locator('.message-card').filter({hasText:'Chilonzor → Jartepa'})).toHaveCount(1);
});
