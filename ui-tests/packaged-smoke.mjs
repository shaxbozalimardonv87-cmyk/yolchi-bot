import {chromium} from '@playwright/test';
import {createHmac,randomUUID} from 'node:crypto';
import {writeFile} from 'node:fs/promises';
const base='http://127.0.0.1:8088';
const fields={auth_date:String(Math.floor(Date.now()/1000)),query_id:randomUUID(),user:JSON.stringify({id:1001,first_name:'Synthetic'})};
const secret=createHmac('sha256','WebAppData').update('LOCAL_SYNTHETIC_TEST_TOKEN').digest();
fields.hash=createHmac('sha256',secret).update(Object.keys(fields).sort().map(k=>`${k}=${fields[k]}`).join('\n')).digest('hex');
const initData=new URLSearchParams(fields).toString();
const browser=await chromium.launch({channel:'chrome',headless:true,args:['--disable-background-networking']});
try {
 const page=await browser.newPage({viewport:{width:1440,height:1000}});const errors=[];
 page.on('pageerror',e=>errors.push(e.message));page.on('response',r=>{if(r.url().startsWith(base)&&r.status()>=500)errors.push(`${r.status()} ${new URL(r.url()).pathname}`);});
 await page.route('**/*',route=>{
  const url=route.request().url();
  if(url.startsWith(base+'/'))return route.continue();
  if(url.startsWith('https://telegram.org/'))return route.fulfill({contentType:'application/javascript',body:`window.Telegram={WebApp:{initData:${JSON.stringify(initData)},ready(){},expand(){},setHeaderColor(){}}};`});
  return route.abort();
 });
 await page.goto(base);await page.getByRole('heading',{name:'Umumiy holat',exact:true}).waitFor();
 const tabs=['Tekshirish','Mijoz so‘rovlari','Manba guruhlar','Yo‘nalishlar','Yuborish navbati','Userbot','Jamoa','Filtr qoidalari','Hududlar','Sozlamalar','Ogohlantirishlar','Amallar tarixi','Umumiy holat'];
 for(const name of tabs){await page.getByRole('button',{name,exact:true}).click();await page.getByRole('heading',{name,exact:true}).waitFor();await page.waitForLoadState('networkidle');if(await page.getByRole('alert').count())throw new Error(`Visible API error in ${name}`);}
 await page.screenshot({path:'../reports/packaged-dashboard.png',fullPage:true});
 if(errors.length)throw new Error(errors.join('\n'));
 await writeFile('../reports/packaged-browser.json',JSON.stringify({pass:true,sections:tabs.length,artifact:'Production Docker image',serverErrors:0,browserErrors:0,network:'Localhost only; Telegram JS fulfilled locally'},null,2)+'\n');console.log('PACKAGED_BROWSER_PASS 13 sections');
} finally {await browser.close();}
