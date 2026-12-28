{ // as long as a page holds this line, the server stays
  const hold = () => { new WebSocket(`ws://${location.host}/here`).onclose = () => setTimeout(hold, 1000) }
  hold()
}

const $ = id => document.getElementById(id)
const canvas = $('brain'), pen = canvas.getContext('2d', { alpha: false })
const calm = matchMedia('(prefers-reduced-motion: reduce)').matches
const look = { yaw: 0, pitch: 0.08, distance: 1050, side: 0 }, wanted = { ...look, distance: 880 }
let socket, touched = 0, afresh = false, moved = -1e9, frames = 0, since = performance.now(), facts = null, next = null, told = ''

function connect() {
  socket = new WebSocket(`ws://${location.host}/brain`)
  socket.binaryType = 'arraybuffer'
  socket.onopen = ask
  socket.onmessage = e => typeof e.data === 'string' ? hear(JSON.parse(e.data)) : arrive(e.data)
  socket.onclose = e => {
    if (e.code === 4000) { say('The brain moved to another tab. Reload this page to get it back.'); return }
    say('Connection lost. Trying again.'); next = null; setTimeout(connect, 2000)
  }
}

/** Milliseconds of life in a second: from 2 to 110. */
const pace = () => 2 * 55 ** ($('pace').value / 100)

function ask() {
  if (socket.readyState !== WebSocket.OPEN) return
  if (!calm && performance.now() - moved > 5000) wanted.yaw = Math.sin(performance.now() / 14000) * 0.45
  for (const k of ['yaw', 'pitch', 'distance']) look[k] += (wanted[k] - look[k]) * 0.07
  socket.send(JSON.stringify({ ...look, pace: pace(), touched, afresh }))
  afresh = false
}

/** Shows a picture with the next refresh of the screen, and lets the server draw another one meanwhile. */
function arrive(bytes) {
  const behind = next !== null
  next = bytes
  if (behind) return
  ask()
  requestAnimationFrame(() => {
    if (next === null) return // the connection was lost meanwhile
    const late = next !== bytes
    pen.putImageData(new ImageData(new Uint8ClampedArray(next), canvas.width, canvas.height), 0, 0)
    next = null; frames++
    const now = performance.now()
    if (now - since > 1000) { count(Math.round(frames * 1000 / (now - since))); frames = 0; since = now }
    if (late) ask()
  })
}

const number = n => Math.round(n).toLocaleString('en')
const count = pictures => { if (facts) $('count').textContent = `${number(facts.neurons)} neurons, ${number(facts.connections)} connections, ${pictures} pictures a second` }

function hear(news) {
  if (!news.ready) {
    say(news.problem ? 'The brain did not start: ' + news.problem : news.doing)
    if (!news.problem) setTimeout(ask, 300)
    return
  }
  facts = news
  const { life, firing, mouth, leg } = news.state
  $('life').textContent = life < 1000 ? `${number(life)} ms` : `${(life / 1000).toFixed(2)} s`
  $('firing').textContent = number(firing)
  $('mouth').textContent = `${number(mouth)} a second`
  $('cleaning').textContent = `${number(leg)} a second`
  $('mouthpart').style.transform = `translateY(${-34 + 40 * Math.min(1, mouth / 70)}px)`
  const wipes = Math.min(1, leg / 25)
  $('leg').style.opacity = Math.min(1, wipes * 4)
  $('leg').style.transform = `translate(${-46 + 46 * wipes}px, ${40 - 40 * wipes}px) rotate(${wipes > 0.3 && !calm ? Math.sin(performance.now() / 110) * 7 : 0}deg)`
  tell(mouth, leg)
}

/** What the fly does, in words. */
function tell(mouth, leg) {
  const sugar = touched & 1, bitter = touched & 2, water = touched & 4, antenna = touched & 8
  let text = 'This brain is at rest. Give it something to feel.'
  if (leg > 12) text = 'It wants to clean its antennae.'
  if (mouth > 45) text = 'It wants to eat: the mouth goes out.'
  else if (mouth > 10 && water) text = 'It wants to drink, a little.'
  else if (sugar && bitter) text = 'Sweet, but bitter too. It refuses.'
  else if (touched && leg <= 12) text = bitter ? 'Bitter. The mouth stays in.' : sugar || water ? 'It tastes something. The signal is on its way.' : antenna ? 'Something touches it. The signal is on its way.' : text
  say(text)
}

function say(text) { if (text !== told) { told = text; $('said').textContent = text } }

for (const b of document.querySelectorAll('[data-sense]')) b.onclick = () => {
  touched ^= 1 << b.dataset.sense
  b.setAttribute('aria-pressed', (touched >> b.dataset.sense & 1) === 1)
}
$('afresh').onclick = () => {
  touched = 0; afresh = true
  for (const b of document.querySelectorAll('[data-sense]')) b.setAttribute('aria-pressed', false)
}
const slow = () => { $('slow').textContent = `${Math.round(1000 / pace())} times slower than life` }
$('pace').oninput = slow; slow()

const fingers = new Map()
canvas.addEventListener('pointerdown', e => { canvas.setPointerCapture(e.pointerId); fingers.set(e.pointerId, e) })
canvas.addEventListener('pointermove', e => {
  const before = fingers.get(e.pointerId)
  if (!before) return
  moved = performance.now()
  if (fingers.size === 1) {
    wanted.yaw -= (e.clientX - before.clientX) * 0.005
    wanted.pitch = Math.max(-1.45, Math.min(1.45, wanted.pitch + (e.clientY - before.clientY) * 0.005))
  } else {
    const other = [...fingers.values()].find(f => f.pointerId !== e.pointerId), apart = f => Math.hypot(f.clientX - other.clientX, f.clientY - other.clientY)
    zoom(apart(before) / Math.max(1, apart(e)))
  }
  fingers.set(e.pointerId, e)
})
for (const kind of ['pointerup', 'pointercancel']) canvas.addEventListener(kind, e => fingers.delete(e.pointerId))
const zoom = by => { wanted.distance = Math.max(120, Math.min(1800, wanted.distance * by)); moved = performance.now() }
canvas.addEventListener('wheel', e => { e.preventDefault(); zoom(Math.exp(Math.max(-60, Math.min(60, e.deltaY)) * 0.002)) }, { passive: false })

connect()
