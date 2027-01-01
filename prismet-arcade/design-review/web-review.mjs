import { chromium } from 'playwright';
import fs from 'node:fs/promises';
import path from 'node:path';
import { fileURLToPath } from 'node:url';
const output = path.join(path.dirname(fileURLToPath(import.meta.url)), 'after');
const browser = await chromium.launch({headless:true,executablePath:process.env.CHROME_BIN});
try {
 for (const [name,width,height] of [['web-phone',390,844],['web-desktop',1280,860]]) {
  const ctx=await browser.newContext({viewport:{width,height},colorScheme:name==='web-phone'?'light':'dark',reducedMotion:'reduce'});
  const page=await ctx.newPage();
  const errors=[];
  page.on('pageerror',e=>errors.push(String(e)));
  await page.route('**/*',r=>r.request().url().startsWith('http://127.0.0.1:5087/') ? r.continue():r.abort());
  await page.goto('http://127.0.0.1:5087/arcade');
  const games=await page.evaluate(async()=> (await import('/arcade/catalog.js')).catalog.filter(x=>x.category!=='Lenses'));
  const folder=path.join(output,name); await fs.mkdir(folder,{recursive:true});
  await page.locator('[data-card="2048"]').first().scrollIntoViewIfNeeded();
  await page.screenshot({path:path.join(folder,'library.png')});
  const result=[];
  for(const game of games){
   await page.goto('http://127.0.0.1:5087'+game.href);
   await page.waitForFunction(id=>document.querySelector('#game-board, .game-board')?.dataset.game===id && document.querySelector('#game-art')?.naturalWidth>0,game.id,{timeout:6000});
   const board=page.locator('.game-board').first();
   await board.scrollIntoViewIfNeeded();
   const info=await board.evaluate(b=>{
    const parent=b.closest('.board-scroll')||b.parentElement;
    return {overflow:document.documentElement.scrollWidth-innerWidth,boardWidth:Math.round(b.getBoundingClientRect().width),available:Math.round(parent.getBoundingClientRect().width),children:b.querySelectorAll('*').length,art:document.getElementById('game-art').currentSrc.split('/').at(-1)};
   });
   await page.screenshot({path:path.join(folder,game.id+'.png')});
   result.push({id:game.id,...info});
  }
  await fs.writeFile(path.join(folder,'measurements.json'),JSON.stringify({games:result,errors},null,2));
  console.log(name, result.length,'games',errors.length,'browser errors'); console.log(result.filter(x=>x.overflow>1||x.boardWidth>x.available+4));
  if(result.some(x=>x.overflow>1 || !x.children || !x.art.endsWith('.webp')) || errors.length) process.exitCode=1;
  await ctx.close();
 }
}finally{await browser.close();}

