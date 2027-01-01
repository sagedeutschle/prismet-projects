const {chromium}=require('playwright')
const assert=require('node:assert/strict')
const {pathToFileURL}=require('node:url')
const path=require('node:path')
const out=__dirname, key='borrowed-sea.local.v1'
;(async()=>{
const b=await chromium.launch({headless:true,executablePath:process.env.CHROME_BIN,args:['--disable-webgl']})
try{
const p=await b.newPage({offline:true,viewport:{width:1200,height:800},reducedMotion:'reduce'})
p.setDefaultTimeout(8000)
p.on('pageerror',e=>console.log(e.message))
await p.goto(pathToFileURL(path.resolve('The Borrowed Sea.html')).href)
const read=()=>p.evaluate(k=>JSON.parse(localStorage.getItem(k)),key)
const click=async k=>p.locator('[data-do="'+k+'"]').first().click()
await p.evaluate(k=>{
let s=Sea.create({seats:[0,1],humans:[0,1],seed:9});let steps=0
while(s.round<14||s.turn!==1){Sea.play(s,{type:'end'});if(++steps>30)throw Error("timeline failed")}
localStorage.setItem(k,JSON.stringify(s))
},key)
await p.reload();await click('end');await click('pass')
assert.equal((await read()).winner.type,'time')
console.log('Result',await p.locator('#heading').innerText())
await click('close')
console.log('After X',await p.evaluate(()=>({open:popup.open,view:popup.className})))
assert.equal(await p.locator("dialog[open]").count(),0);await click("results");assert.equal(await p.locator("dialog.results[open]").count(),1)
await p.keyboard.press('Escape')
console.log('After Esc',await p.evaluate(()=>({open:popup.open,view:popup.className})))

await click("results")
const history = p.locator('[data-do="history"]:visible')
console.log(await history.evaluateAll(elements=>elements.map(el=>({label:el.innerText,parent:el.closest("dialog,header").tagName}))))
assert.equal(await history.count(),2)
let hit=false
try {await history.first().click({timeout:1000})}catch(e){hit=e.message.includes('intercepts pointer events')}
assert(hit)
console.log("First visible Chronicle blocked by results modal")
await p.locator('dialog [data-do="history"]').click()
assert(await p.locator('dialog.history[open]').count())
await click("close")
console.log("Chronicle under dialog works")
await p.setViewportSize({width:390,height:844})
await click('menu');await p.locator('dialog [data-do=setup]').click();await click('faction-3');await click('seats-4');await click('start')
assert.equal((await read()).players[0].faction,3)
await p.locator('#isles [data-do=tile-10]').click()
await p.locator('#panel button.act').filter({hasText:'Found port'}).first().click()
await p.locator('#bar [data-do=victory]').click()
await p.screenshot({path:path.join(out,'victory-390.png'),fullPage:true})
assert(await p.evaluate(()=>document.documentElement.scrollWidth===innerWidth))
await click('close');await p.locator('header [data-do=rules]').click();await click('close')
console.log('Mobile four-player setup, island action, victory details and rules OK')
}finally{await b.close()}
})().catch(e=>{console.error(e);process.exit(1)})
