import {chromium} from 'playwright';
import {pathToFileURL} from 'node:url';
import assert from 'node:assert/strict';
import fs from 'node:fs/promises';
const browser=await chromium.launch({headless:true,executablePath:process.env.CHROME_BIN});
try{
 const page=await browser.newPage({viewport:{width:320,height:656},offline:true});
 const errors=[];page.on('pageerror',e=>errors.push(String(e)));
 await page.goto(pathToFileURL(process.argv[2]).href+'#spider');
 const title=page.locator('#game-title');
 assert.equal(await title.textContent(),'Spider');
 for(const label of ['iPhone · larger cards','iPad · larger cards','Android','Web · phone','Earlier iPhone design']){
  await page.locator('#device').selectOption({label});await page.locator('#screenshot').evaluate(i=>i.decode());
  assert(await page.evaluate(()=>document.documentElement.scrollWidth<=innerWidth));
 }
 await page.locator('#close').click();
 await page.locator('#show-library').click();await page.locator('#device').selectOption({label:'Largest text · 320 pt'});
 await page.locator('#screenshot').evaluate(i=>i.decode());assert.equal(await title.textContent(),'Arcade library');
 await page.keyboard.press('Escape');
 await page.locator('[data-family="Practice tables"]').click();
 await page.locator('#find').fill('blackjack');await page.locator('.card').click();
 await page.locator('#device').selectOption({label:'iPhone · round'});await page.locator('#screenshot').evaluate(i=>i.decode());
 await page.keyboard.press('Escape'); assert.equal(await page.locator('.card').count(),1);
 assert.deepEqual(errors,[]);console.log('Relocated ZIP opened offline at 320 px, deep-linked to Spider, switched five editions, viewed the largest-text library and the played Blackjack hand.');
}finally{await browser.close();}
