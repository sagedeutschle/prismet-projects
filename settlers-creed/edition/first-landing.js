// The lesson graph comes from HexTutorial.perform, including every legal raider destination.
// Practice never opens a game session or writes to the player's save.
import {renderPracticeBoard} from './game/table.js';

const legalChoices = {placeSettlement: 'settlements', placeCity: 'cities', placeRoad: 'roads', moveRobber: 'raiderHexes'};
const resourceNames = {brick: 'Brick', lumber: 'Lumber', wool: 'Wool', grain: 'Grain', ore: 'Ore'};
let lessonData;
let activeDialog;

function el(tag, text) {
  const node = document.createElement(tag);
  if (text !== undefined) node.textContent = text;
  return node;
}
function control(text, click) {
  const button = el('button', text);
  button.type = 'button';
  button.addEventListener('click', click);
  return button;
}
function lesson() {
  lessonData ??= fetch('./assets/first-landing.json').then(response => {
    if (!response.ok) throw new Error('Practice board unavailable');
    return response.json();
  }).catch(error => { lessonData = undefined; throw error; });
  return lessonData;
}

export function openFirstLanding(opener, options = {}) {
  if (activeDialog?.open) return;
  if (!document.getElementById('first-landing-style')) {
    const link = el('link');
    link.rel = 'stylesheet'; link.href = './first-landing.css'; link.id = 'first-landing-style';
    document.head.append(link);
  }
  const dialog = el('dialog');
  activeDialog = dialog;
  dialog.className = 'ed-dialog landing-lesson';
  dialog.setAttribute('aria-labelledby', 'landing-title');
  const close = () => dialog.close();
  dialog.addEventListener('close', () => {
    dialog.remove();
    if (activeDialog === dialog) activeDialog = undefined;
    if (opener?.isConnected) opener.focus();
  }, {once:true});
  const body = el('div'), header = el('header'), heading = el('h2', 'First Landing');
  heading.id = 'landing-title';
  header.append(heading, control('Exit practice', close));
  const progress = el('p'), objective = el('h3'), instruction = el('p'), board = el('div'), hand = el('p');
  objective.tabIndex = -1;
  board.className = 'landing-board';
  const actions = el('div'), details = el('details'), more = el('p'), summary = el('summary', 'More info');
  actions.className = 'landing-actions'; details.append(summary, more);
  instruction.textContent = 'Loading practice board…';
  body.append(header, progress, objective, instruction, board, hand, actions, details);
  dialog.append(body); document.body.append(dialog); dialog.showModal();

  let cursor = 0;
  function draw(data, index) {
    cursor = index;
    const moment = data.moments[index];
    const done = moment.choices.length === 0;
    progress.textContent = done ? 'Practice complete' : 'Step ' + (moment.step + 1) + ' of 12';
    objective.textContent = moment.title;
    instruction.textContent = moment.instruction;
    more.textContent = moment.moreInfo;
    details.open = false;
    const dice = moment.roll ? 'Dice ' + moment.roll.a + ' + ' + moment.roll.b + ' · ' : '';
    hand.textContent = dice + 'Score ' + moment.score + ' · ' + Object.entries(resourceNames).map(([id, name]) => name + ' ' + moment.hand[id]).join(' · ');
    const move = choice => { if (dialog.open && cursor === index) draw(data, choice.next); };
    const legal = {settlements:[], roads:[], cities:[], raiderHexes:[]};
    for (const {action} of moment.choices) {
      const [type, payload] = Object.entries(action)[0];
      if (legalChoices[type]) legal[legalChoices[type]].push(payload._0);
    }
    const view = {board:data.board, game:{...moment, tiles:data.tiles}, legal};
    renderPracticeBoard(board, view, action => {
      const [type, payload] = Object.entries(action)[0];
      const choice = moment.choices.find(c => c.action[type]?._0 === payload._0 && type in c.action);
      if (choice) move(choice);
    },options);
    actions.replaceChildren();
    for (const choice of moment.choices) actions.append(control(choice.label, () => move(choice)));
    if (done) actions.append(control('Finish practice', close), control('Practice again', () => draw(data, 0)));
    objective.focus({preventScroll:true});
    dialog.scrollTop = 0;
  }
  function load() {
    lesson().then(data => { if (dialog.open) draw(data, 0); }).catch(() => {
      if (!dialog.open) return;
      instruction.textContent = 'The practice board could not load.';
      actions.replaceChildren(control('Try again', load));
    });
  }
  load();
}
