import { chromium } from 'playwright';
import fs from 'node:fs/promises';
import path from 'node:path';
import { fileURLToPath, pathToFileURL } from 'node:url';
import assert from 'node:assert/strict';
const root=path.dirname(fileURLToPath(import.meta.url));
const file=pathToFileURL(path.join(root,'Review','index.html')).href;
const browser=await chromium.launch({executablePath:process.env.CHROME_BIN,headless:true});
try {
 const page=await browser.newPage({viewport:{width:1350,height:1000},deviceScaleFactor:1});
 const errors=[]; page.on('pageerror',e=>errors.push(String(e)));
 await page.goto(file);
 await page.locator('.card').first().waitFor(); await page.evaluate(()=>document.fonts.ready);
 assert.equal(await page.locator('.card').count(),21);
 await page.screenshot({path:path.join(root,'review-library.png')});
 await page.locator('#show-library').click();await page.locator('select').selectOption({label:'iPad · landscape'});
 await page.locator('#screenshot').evaluate(i=>i.decode());assert.equal(await page.locator('#game-title').textContent(),'Arcade library');
 await page.keyboard.press('Escape');
 await page.getByRole('button',{name:'View Lights Out',exact:true}).click();
 await page.waitForFunction(()=>document.querySelector('#screenshot').naturalWidth>0);
 assert.equal(await page.locator('dialog').getAttribute('open'),'');
 await page.locator('select').selectOption({label:'Android'});
 await page.locator('#screenshot').evaluate(i=>i.decode());
 await page.locator('select').selectOption({label:'iPhone'}); await page.locator('#screenshot').evaluate(i=>i.decode());
 await page.screenshot({path:path.join(root,'review-screen.png')});
 await page.keyboard.press('Escape');
 await page.locator('[data-family="Practice tables"]').click();
 assert.equal(await page.locator('.card').count(),21);
 await page.locator('#find').fill('sic bo'); assert.equal(await page.locator('.card').count(),1);
 await page.locator('.card').click(); await page.locator('#screenshot').evaluate(i=>i.decode());
 assert.equal(await page.locator('#game-title').textContent(),'Sic Bo Outcome Lab');
 await page.setViewportSize({width:390,height:844}); await page.screenshot({path:path.join(root,'review-mobile.png')});
 assert(await page.evaluate(()=>document.documentElement.scrollWidth <= innerWidth));
 const total=await page.evaluate(async()=>{
  const seen=new Set();
  for(const record of [...window.arcadeReview, window.arcadeLibrary]){
   for(const src of [record.art,record.deck,...record.shots.map(s=>s.src)].filter(Boolean)){
    if(seen.has(src))continue;seen.add(src);const i=new Image();i.src=src;await i.decode();if(i.naturalWidth<10)throw Error(src);
   }
  }
  return seen.size;
 });
 assert.deepEqual(errors,[]);
 console.log('42 prints, 2 collection filters, search, keyboard close, platform switching, mobile sizing,',total,'decoded assets; no page errors.');
}finally{await browser.close();}

