const assert=require('node:assert/strict')
require(process.cwd()+'/src/game.js')
require(process.cwd()+'/src/bot.js')
const goals=['crown','atlas','council']
for (const [first,second] of [[0,1],[2,3]]){
const result={factions:[first,second].map(i=>Sea.factions[i].name),games:0,first:0,second:0,tie:0,byWinner:{}}
for(let i=0;i<60;i++)for(const g of goals)for(const h of goals){
if(h===g)continue
for(const flip of [true,false]){
let s=Sea.create({seats:flip?[second,first]:[first,second],humans:[],seed:Math.imul(i+1,2654435761)>>>0})
s.players[0].goal=flip?h:g
s.players[1].goal=flip?g:h
let t=0
while(!s.winner){
assert(++t<500)
const a=Bots.next(s)
assert.equal(Sea.play(s,a),'')
if(s.offered)assert.ok(Sea.resolveTrade(s,Bots.accept(s,s.offered)))
}
result.games++
let winner=s.winner.players
result[winner.length===2?'tie':winner[0]===0?'first':'second']++
const w=winner.length===2?'both':Sea.factions[s.players[winner[0]].faction].name
result.byWinner[w]=(result.byWinner[w]||0)+1
}
}
console.log(result)
}
