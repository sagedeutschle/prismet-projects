const {chromium}=require('playwright')
const assert=require('node:assert/strict')
const {pathToFileURL}=require('node:url')
const path=require('node:path')
const out=__dirname, key='borrowed-sea.local.v1'
;(async()=>{
const errors=[]
const b=await chromium.launch({headless:true,executablePath:process.env.CHROME_BIN,args:['--enable-unsafe-swiftshader','--use-angle=swiftshader']})
try{
for (let width of [375,320,1320]){
const p=await b.newPage({offline:true,viewport:{width,height:820},reducedMotion:'reduce',hasTouch:width<600,isMobile:width<600})
p.on('pageerror',e=>errors.push(e.message)); p.on('request',req=>{if(/^https?:/.test(req.url()))errors.push(req.url())})
p.setDefaultTimeout(25000)
if(width<=375)await p.addInitScript(()=>{let orig=HTMLCanvasElement.prototype.getContext;HTMLCanvasElement.prototype.getContext=function(k,...r){if(k.includes('webgl'))return null;return orig.apply(this,[k,...r])}})
await p.goto(pathToFileURL(path.resolve('The Borrowed Sea.html')).href)
const read=()=>p.evaluate(k=>JSON.parse(localStorage.getItem(k)),key)
const click=async k=>{let locator=p.locator('[data-do="'+k+'"]').first();if(width<600)await locator.tap();else await locator.click()}
const shot=name=>p.screenshot({path:path.join(out,'sea-'+width+'-'+name+'.png')})
console.log({width,layout:await p.evaluate(()=>({width:innerWidth,scroll:document.body.scrollWidth,world:!document.querySelector('#world').hidden,islands:document.querySelectorAll('.island').length}))})
await shot('start')
let before=await read()
await click('act-0'); assert.equal((await read()).actions,1)
await click('undo');assert.deepEqual(await read(),before)
await click('menu'); await click('setup');await click('seats-2');await click('human-2');await click('start')
assert((await read()).players.every(p=>p.human))
await click('trade');await click('confirmTrade');assert.ok((await read()).offered)
await p.reload();await click('accept');assert.equal((await read()).players[0].seals,1)
if(await p.locator("#popup.handoff[open]").count()){console.log("New return-to-offerer prompt");await click("ready")}
await click('end');await click('pass');assert.equal((await read()).turn,1)
assert.equal(await p.locator('#popup.handoff').count(),1)
await click('ready')
await p.reload()
assert.equal((await read()).turn,1)
console.log(width,'settle, undo, pass and play, reload during open deal, accept, pass and reload OK')
if(width===1320){
await p.evaluate(k=>{
let s=Sea.create({seats:[0,1],humans:[0,1],seed:9});let steps=0
while(s.round<14||s.turn!==1){Sea.play(s,{type:'end'});if(++steps>30)throw Error("timeline failed")}
localStorage.setItem(k,JSON.stringify(s))
},key)
await p.reload();await click('end');await click('pass')
assert.equal((await read()).winner.type,'time')
await shot('won')
console.log('Game result',await p.locator('#heading').innerText())
await click('close')
console.log('After X',await p.evaluate(()=>({open:popup.open,view:popup.className})))
assert.equal(await p.locator("dialog[open]").count(),0);await click("results");assert.equal(await p.locator("dialog.results[open]").count(),1)
await p.keyboard.press('Escape')
console.log('After Esc',await p.evaluate(()=>({open:popup.open,view:popup.className})))
assert.equal(await p.locator("dialog[open]").count(),0);await click("results");await p.locator("#popup [data-do=setup]").click();await click("start");assert.equal((await read()).winner,null);console.log("re-open results -> new game OK")
}
await p.close()
}
}finally{await b.close();console.log('runtime, external network issues',errors)}
})().catch(e=>{console.error(e);process.exit(1)})
