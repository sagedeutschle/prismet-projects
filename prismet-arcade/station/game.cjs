const fs=require('node:fs'), path=require('node:path'),{chromium}=require('playwright');
(async()=>{
const b=await chromium.launch({executablePath:process.env.CHROME_BIN,headless:true});
try {
const page=await b.newPage({viewport:{width:390,height:844},deviceScaleFactor:2,hasTouch:true,isMobile:true,serviceWorkers:'block',colorScheme:'dark'}),folder=process.env.A;
page.on('pageerror',e=>console.log(e.message.slice(0,140)))
await page.route('**/*',async r=>{
 const url=new URL(r.request().url()),file=path.resolve(folder,'.'+(url.pathname==='/arcade/chess'?'/game.html':url.pathname));
 if(url.hostname!=='station.invalid'||!file.startsWith(folder+'/')||!fs.existsSync(file)||!fs.statSync(file).isFile())return r.abort();
 return r.fulfill({path:file})
});
await page.goto('https://station.invalid/arcade/chess');await page.waitForTimeout(510);

const square=(key)=>page.locator('#board [aria-label^="'+key+':"]');
console.log("phone demo", await page.title());
for(const [tap,name] of [[null,'01-Board'],['e2','02-Selected'],['e4','03-Move']]){
 if(tap)await square(tap).tap({timeout:1800});
 await page.waitForTimeout(330);
 console.log(name, await square('e2').getAttribute('aria-label'), await square('e4').getAttribute('aria-label'),(await page.locator('body').innerText()).split('TURN')[1].slice(0,19));
 await page.screenshot({path:'../References/'+name+'.png'})
}
if(!(await square('e4').getAttribute('aria-label')).includes('white pawn'))throw Error("No pawn");
const route=await page.evaluate(async()=>{
 const {stationRoute}=await import('/station-routes.js');
 return ['chess','library','snake'].map(id=>stationRoute({source:window,origin:location.origin,data:{type:'prismet-arcade',id}},window,location.origin))
});
console.log('handler only',route)
}finally{await b.close()}
})()
