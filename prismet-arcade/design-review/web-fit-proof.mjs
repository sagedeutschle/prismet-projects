import { chromium } from 'playwright';
import assert from 'node:assert/strict';
import fs from 'node:fs/promises';
const browser=await chromium.launch({executablePath:process.env.CHROME_BIN,headless:true});
try {
 const page=await browser.newPage({viewport:{width:375,height:667}});
 const measure=()=>page.locator('.board-scroll').evaluate(s=>({available:s.clientWidth,needed:s.scrollWidth,window:document.documentElement.scrollWidth}));
 for(const id of ['minesweeper','nonogram','gomoku','sea-battle','catan','solitaire','spider','brick-bench']){
  await page.goto('http://127.0.0.1:5087/arcade/'+id);
  const button=page.getByRole('button',{name:'Enlarge board',exact:true});
  await button.waitFor();
  const first=await measure();
  assert(first.needed<=first.available+2,id+' in fit mode '+JSON.stringify(first));
  await button.click();
  const enlarged=await measure();
  assert(enlarged.needed>enlarged.available+2,id+' in enlarged mode '+JSON.stringify(enlarged));
  await page.getByRole('button',{name:'Fit board',exact:true}).click();
  const last=await measure();assert.equal(last.needed,first.needed);assert.equal(last.window,375);
  console.log(id,JSON.stringify({first,enlarged,last}));
 }
}finally{await browser.close();}

