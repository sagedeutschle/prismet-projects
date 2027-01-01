import {chromium} from 'playwright';
import fs from 'node:fs/promises';
import path from 'node:path';
import {fileURLToPath} from 'node:url';
const output=path.dirname(fileURLToPath(import.meta.url));
const browser=await chromium.launch({headless:true,executablePath:process.env.CHROME_BIN});
const results=[],problems=[];
try{
 const p=await browser.newPage({viewport:{width:375,height:812},reducedMotion:'reduce'});await p.goto('http://127.0.0.1:5087/arcade');
 const games=await p.evaluate(async()=>(await import('/arcade/catalog.js')).catalog.filter(g=>g.category!=='Lenses'));
 for(const width of [320,360,430,550,768,1024,1440]){
  await p.setViewportSize({width,height:850});
  for(const game of games){
   await p.goto('http://127.0.0.1:5087'+game.href);
   await p.waitForFunction(id=>document.querySelector('.game-board')?.dataset.game===id && document.querySelector('#game-art')?.naturalWidth>0,game.id);
   const box=await p.evaluate(()=>{const b=document.querySelector('.board-scroll');return {width:innerWidth,page:document.documentElement.scrollWidth,available:b.clientWidth,needed:b.scrollWidth};});
   const row={id:game.id,...box};
   if(box.page>width+2||box.needed>box.available+2)problems.push(row);
   results.push(row);
  }
 }
}finally{await browser.close();}
await fs.writeFile(path.join(output,'tests','web-matrix.json'),JSON.stringify({results,problems},null,2));
console.log(results.length+' game layouts; '+problems.length+' overflows',problems);process.exitCode=problems.length?1:0;
