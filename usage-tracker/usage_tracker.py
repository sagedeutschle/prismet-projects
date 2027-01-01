#!/usr/bin/env python3
"""Claude + Codex usage tracker — a little always-on window.

Scans local Claude Code session logs (all accounts) and Codex rollout logs,
aggregates token usage per provider/account/day, and serves a compact live
dashboard. Opens in a native window (pywebview) when available, else Safari.

Usage:  python3 usage_tracker.py            # scan + open window
        python3 usage_tracker.py --print    # scan + print JSON, no window
        python3 usage_tracker.py --port N    # pick a port (default 8787)

All data is read-only and stays local. Dollar figures are ESTIMATES of the
API-equivalent price; Claude/Codex subscription plans are not billed per token.
"""
from __future__ import annotations

import argparse
import glob
import json
import os
import threading
import time
from datetime import datetime, date, timedelta
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

HOME = os.path.expanduser("~")

# --- where the logs live -----------------------------------------------------
CLAUDE_ACCOUNTS = {
    "default": os.path.join(HOME, ".claude"),
}
CODEX_SESSIONS = os.path.join(HOME, ".codex", "sessions")

# --- est. API-equivalent rates, $ per 1M tokens (edit freely) ----------------
# Subscriptions aren't metered per token; these are a rough cost proxy only.
CLAUDE_RATES = {
    "opus":    {"in": 15.0, "out": 75.0, "cw": 18.75, "cr": 1.50},
    "fable":   {"in": 15.0, "out": 75.0, "cw": 18.75, "cr": 1.50},  # est premium tier
    "mythos":  {"in": 15.0, "out": 75.0, "cw": 18.75, "cr": 1.50},
    "sonnet":  {"in": 3.0,  "out": 15.0, "cw": 3.75,  "cr": 0.30},
    "haiku":   {"in": 0.80, "out": 4.0,  "cw": 1.00,  "cr": 0.08},
    "default": {"in": 3.0,  "out": 15.0, "cw": 3.75,  "cr": 0.30},
}
CODEX_RATES = {"in": 1.25, "cr": 0.125, "out": 10.0}  # est GPT-5-class API rates

# --- per-file parse cache (path -> (mtime, size, result)) --------------------
_cache: dict[str, tuple] = {}
_cache_lock = threading.Lock()

SNAPSHOT: dict = {"status": "starting", "updated": None}
SNAP_LOCK = threading.Lock()


def _local_date(ts: str) -> str | None:
    if not ts:
        return None
    try:
        dt = datetime.fromisoformat(ts.replace("Z", "+00:00")).astimezone()
        return dt.date().isoformat()
    except Exception:
        return None


def _model_family(model: str) -> str:
    m = (model or "").lower()
    for fam in ("opus", "fable", "mythos", "sonnet", "haiku"):
        if fam in m:
            return fam
    return "default"


def _claude_cost(model: str, inp: int, out: int, cw: int, cr: int) -> float:
    r = CLAUDE_RATES.get(_model_family(model), CLAUDE_RATES["default"])
    return (inp * r["in"] + out * r["out"] + cw * r["cw"] + cr * r["cr"]) / 1_000_000.0


def _parse_claude_file(path: str) -> dict:
    """Return per-day + per-model token tallies for one Claude jsonl file."""
    days: dict[str, dict] = {}
    models: dict[str, dict] = {}
    seen: set = set()
    msgs = 0
    try:
        with open(path, "r", errors="ignore") as fh:
            for line in fh:
                line = line.strip()
                if not line or '"usage"' not in line:
                    continue
                try:
                    o = json.loads(line)
                except Exception:
                    continue
                if o.get("type") != "assistant":
                    continue
                msg = o.get("message")
                if not isinstance(msg, dict):
                    continue
                usage = msg.get("usage")
                if not isinstance(usage, dict):
                    continue
                # dedup resumed/duplicated lines
                key = (msg.get("id"), o.get("requestId"))
                if key != (None, None):
                    if key in seen:
                        continue
                    seen.add(key)
                d = _local_date(o.get("timestamp")) or "unknown"
                model = msg.get("model") or "unknown"
                inp = int(usage.get("input_tokens", 0) or 0)
                out = int(usage.get("output_tokens", 0) or 0)
                cw = int(usage.get("cache_creation_input_tokens", 0) or 0)
                cr = int(usage.get("cache_read_input_tokens", 0) or 0)
                cost = _claude_cost(model, inp, out, cw, cr)
                for bucket, k in ((days.setdefault(d, {}), None), (models.setdefault(model, {}), None)):
                    bucket["in"] = bucket.get("in", 0) + inp
                    bucket["out"] = bucket.get("out", 0) + out
                    bucket["cw"] = bucket.get("cw", 0) + cw
                    bucket["cr"] = bucket.get("cr", 0) + cr
                    bucket["cost"] = bucket.get("cost", 0.0) + cost
                    bucket["msgs"] = bucket.get("msgs", 0) + 1
                msgs += 1
    except Exception:
        pass
    return {"days": days, "models": models, "msgs": msgs}


def _parse_codex_file(path: str) -> dict:
    """One rollout: session total = LAST token_count.total_token_usage."""
    last_total = None
    meta_ts = None
    rate = None
    rate_ts = None
    try:
        with open(path, "r", errors="ignore") as fh:
            for line in fh:
                if '"token_count"' not in line and '"session_meta"' not in line:
                    continue
                try:
                    o = json.loads(line)
                except Exception:
                    continue
                p = o.get("payload") if isinstance(o.get("payload"), dict) else {}
                pt = p.get("type") or o.get("type")
                if pt == "session_meta":
                    meta_ts = p.get("timestamp") or o.get("timestamp")
                elif pt == "token_count":
                    info = p.get("info") or {}
                    tu = info.get("total_token_usage")
                    if isinstance(tu, dict):
                        last_total = tu
                    rl = p.get("rate_limits")
                    if isinstance(rl, dict) and rl.get("primary"):
                        rate = rl
                        rate_ts = o.get("timestamp")
    except Exception:
        pass
    if last_total is None:
        return {"empty": True, "rate": rate, "rate_ts": rate_ts}
    ts = meta_ts or rate_ts
    d = _local_date(ts) or "unknown"
    inp = int(last_total.get("input_tokens", 0) or 0)
    cached = int(last_total.get("cached_input_tokens", 0) or 0)
    out = int(last_total.get("output_tokens", 0) or 0)
    total = int(last_total.get("total_tokens", 0) or (inp + out))
    # non-cached input is billed at full rate, cached at the cheaper rate
    non_cached = max(0, inp - cached)
    cost = (non_cached * CODEX_RATES["in"] + cached * CODEX_RATES["cr"] + out * CODEX_RATES["out"]) / 1_000_000.0
    return {"day": d, "in": inp, "cached": cached, "out": out, "total": total,
            "cost": cost, "rate": rate, "rate_ts": rate_ts}


def _cached_parse(path: str, parser) -> dict:
    try:
        st = os.stat(path)
    except OSError:
        return {}
    sig = (st.st_mtime, st.st_size)
    with _cache_lock:
        hit = _cache.get(path)
        if hit and hit[0] == sig[0] and hit[1] == sig[1]:
            return hit[2]
    res = parser(path)
    with _cache_lock:
        _cache[path] = (sig[0], sig[1], res)
    return res


def _fmt_tokens(n: int) -> str:
    n = int(n)
    if n >= 1_000_000_000:
        return f"{n/1e9:.2f}B"
    if n >= 1_000_000:
        return f"{n/1e6:.2f}M"
    if n >= 1_000:
        return f"{n/1e3:.1f}K"
    return str(n)


def scan() -> dict:
    today = date.today().isoformat()
    week = {(date.today() - timedelta(days=i)).isoformat() for i in range(7)}

    # ---- Claude ----
    claude_accounts = []
    claude_days_all: dict[str, int] = {}
    for name, root in CLAUDE_ACCOUNTS.items():
        pdir = os.path.join(root, "projects")
        files = glob.glob(os.path.join(pdir, "**", "*.jsonl"), recursive=True)
        acc = {"in": 0, "out": 0, "cw": 0, "cr": 0, "cost": 0.0, "msgs": 0,
               "today": 0, "week": 0, "sessions": len(files), "models": {}}
        for f in files:
            r = _cached_parse(f, _parse_claude_file)
            for d, b in r.get("days", {}).items():
                tot = b["in"] + b["out"] + b["cw"] + b["cr"]
                acc["in"] += b["in"]; acc["out"] += b["out"]
                acc["cw"] += b["cw"]; acc["cr"] += b["cr"]
                acc["cost"] += b["cost"]; acc["msgs"] += b["msgs"]
                claude_days_all[d] = claude_days_all.get(d, 0) + tot
                if d == today:
                    acc["today"] += tot
                if d in week:
                    acc["week"] += tot
            for m, b in r.get("models", {}).items():
                mm = acc["models"].setdefault(m, {"in": 0, "out": 0, "cw": 0, "cr": 0, "cost": 0.0})
                for k in ("in", "out", "cw", "cr", "cost"):
                    mm[k] += b[k]
        acc["total"] = acc["in"] + acc["out"] + acc["cw"] + acc["cr"]
        acc["name"] = name
        claude_accounts.append(acc)

    # ---- Codex ----
    codex_files = glob.glob(os.path.join(CODEX_SESSIONS, "**", "*.jsonl"), recursive=True)
    codex = {"in": 0, "cached": 0, "out": 0, "total": 0, "cost": 0.0,
             "today": 0, "week": 0, "sessions": 0, "days": {}}
    newest_rate = None
    newest_rate_ts = None
    for f in codex_files:
        r = _cached_parse(f, _parse_codex_file)
        if r.get("rate") and (newest_rate_ts is None or (r.get("rate_ts") or "") > newest_rate_ts):
            newest_rate, newest_rate_ts = r["rate"], r.get("rate_ts")
        if r.get("empty") or "total" not in r:
            continue
        codex["sessions"] += 1
        codex["in"] += r["in"]; codex["cached"] += r["cached"]
        codex["out"] += r["out"]; codex["total"] += r["total"]
        codex["cost"] += r["cost"]
        d = r["day"]
        codex["days"][d] = codex["days"].get(d, 0) + r["total"]
        if d == today:
            codex["today"] += r["total"]
        if d in week:
            codex["week"] += r["total"]

    plan = None
    if newest_rate and newest_rate.get("primary"):
        pr = newest_rate["primary"]
        resets = pr.get("resets_at")
        plan = {
            "plan_type": newest_rate.get("plan_type"),
            "used_percent": pr.get("used_percent"),
            "window_minutes": pr.get("window_minutes"),
            "resets_at": resets,
            "resets_human": (datetime.fromtimestamp(resets).astimezone().strftime("%b %-d, %-I%p")
                             if isinstance(resets, (int, float)) else None),
        }
        sec = newest_rate.get("secondary")
        if isinstance(sec, dict) and sec.get("used_percent") is not None:
            plan["secondary_percent"] = sec.get("used_percent")

    # 7-day sparkline series (oldest..today)
    days_order = [(date.today() - timedelta(days=i)).isoformat() for i in range(6, -1, -1)]
    spark = {
        "labels": [d[5:] for d in days_order],
        "claude": [claude_days_all.get(d, 0) for d in days_order],
        "codex": [codex["days"].get(d, 0) for d in days_order],
    }

    claude_total = sum(a["total"] for a in claude_accounts)
    return {
        "status": "ok",
        "updated": datetime.now().astimezone().strftime("%H:%M:%S"),
        "claude": {
            "accounts": sorted(claude_accounts, key=lambda a: -a["total"]),
            "total": claude_total,
            "today": sum(a["today"] for a in claude_accounts),
            "week": sum(a["week"] for a in claude_accounts),
            "cost": sum(a["cost"] for a in claude_accounts),
            "msgs": sum(a["msgs"] for a in claude_accounts),
            "sessions": sum(a["sessions"] for a in claude_accounts),
        },
        "codex": {**codex, "plan": plan},
        "spark": spark,
    }


def scan_loop(interval: int = 15):
    global SNAPSHOT
    first = True
    while True:
        try:
            snap = scan()
        except Exception as e:
            snap = {"status": "error", "error": str(e), "updated": None}
        with SNAP_LOCK:
            SNAPSHOT = snap
        if first:
            first = False
        time.sleep(interval)


# --- HTML (self-contained; polls /data.json) --------------------------------
PAGE = r"""<!doctype html><html lang=en><head><meta charset=utf-8>
<meta name=viewport content="width=device-width,initial-scale=1">
<title>Claude + Codex Usage</title>
<style>
:root{--bg:#0e1116;--panel:#161b22;--panel2:#1c2230;--line:#262d3a;--tx:#e6edf3;--dim:#8b96a5;
--claude:#d97757;--codex:#10a37f;--accent:#6ea8fe;--warn:#e3b341;--bad:#f0655d;}
*{box-sizing:border-box}
body{margin:0;font:13px/1.45 -apple-system,BlinkMacSystemFont,"SF Pro Text",system-ui,sans-serif;
background:var(--bg);color:var(--tx);-webkit-font-smoothing:antialiased;padding:14px}
h1{font-size:14px;margin:0;font-weight:600;letter-spacing:.2px}
.head{display:flex;align-items:center;justify-content:space-between;margin-bottom:12px}
.upd{font-size:11px;color:var(--dim)}
.dot{display:inline-block;width:7px;height:7px;border-radius:50%;background:var(--codex);margin-right:5px;
animation:none}
.scanning .dot{background:var(--warn);animation:pulse 1s infinite}
@keyframes pulse{50%{opacity:.3}}
.card{background:var(--panel);border:1px solid var(--line);border-radius:12px;padding:13px 14px;margin-bottom:11px}
.card h2{font-size:12px;margin:0 0 10px;font-weight:600;display:flex;align-items:center;gap:7px;text-transform:uppercase;letter-spacing:.6px}
.tag{width:9px;height:9px;border-radius:3px;display:inline-block}
.big{display:flex;gap:16px;margin-bottom:11px;flex-wrap:wrap}
.stat{flex:1;min-width:74px}
.stat .n{font-size:20px;font-weight:650;font-variant-numeric:tabular-nums;line-height:1.1}
.stat .l{font-size:10px;color:var(--dim);text-transform:uppercase;letter-spacing:.5px;margin-top:2px}
.rows{border-top:1px solid var(--line);margin-top:4px}
.row{display:flex;align-items:center;gap:8px;padding:6px 0;border-bottom:1px solid var(--line);font-variant-numeric:tabular-nums}
.row:last-child{border-bottom:none}
.row .nm{flex:1;font-weight:500}
.row .sub{color:var(--dim);font-size:11px}
.row .v{color:var(--dim);min-width:58px;text-align:right}
.row .vv{min-width:64px;text-align:right;font-weight:600}
.bar{height:8px;background:var(--panel2);border-radius:5px;overflow:hidden;margin-top:6px}
.bar>span{display:block;height:100%;border-radius:5px}
.plan{background:var(--panel2);border-radius:9px;padding:10px 11px;margin-top:6px}
.plan .t{display:flex;justify-content:space-between;font-size:11px;color:var(--dim)}
.spark{display:flex;align-items:flex-end;gap:3px;height:38px;margin-top:8px}
.spark .b{flex:1;display:flex;flex-direction:column;justify-content:flex-end;gap:1px;min-width:0}
.spark .b i{display:block;border-radius:2px 2px 0 0}
.legend{display:flex;gap:12px;font-size:10px;color:var(--dim);margin-top:5px}
.legend span{display:flex;align-items:center;gap:4px}
.foot{font-size:10px;color:var(--dim);text-align:center;margin-top:4px;line-height:1.5}
.muted{color:var(--dim)}
</style></head><body>
<div class=head>
  <h1>Claude&nbsp;+&nbsp;Codex&nbsp;Usage</h1>
  <div class=upd id=upd><span class=dot></span><span id=updtxt>starting…</span></div>
</div>
<div id=app></div>
<div class=foot id=foot></div>
<script>
const $=s=>document.querySelector(s);
const fmt=n=>{n=+n||0;if(n>=1e9)return (n/1e9).toFixed(2)+'B';if(n>=1e6)return (n/1e6).toFixed(2)+'M';if(n>=1e3)return (n/1e3).toFixed(1)+'K';return ''+n;};
const money=n=>'$'+(+n||0).toLocaleString(undefined,{maximumFractionDigits:(n<100?2:0)});
function sparkHTML(s){
  const max=Math.max(1,...s.claude.map((c,i)=>c+s.codex[i]));
  let bars=s.labels.map((lb,i)=>{
    const ch=Math.round(34*s.claude[i]/max), co=Math.round(34*s.codex[i]/max);
    return `<div class=b title="${lb}: Claude ${fmt(s.claude[i])} · Codex ${fmt(s.codex[i])}">
      <i style="background:var(--codex);height:${co}px"></i>
      <i style="background:var(--claude);height:${ch}px"></i></div>`;
  }).join('');
  return `<div class=spark>${bars}</div>
    <div class=legend><span><i class=tag style="background:var(--claude)"></i>Claude</span>
    <span><i class=tag style="background:var(--codex)"></i>Codex</span>
    <span class=muted>last 7 days · total tokens/day</span></div>`;
}
function render(d){
  const head=$('#upd');
  if(d.status==='ok'){head.classList.remove('scanning');$('#updtxt').textContent='updated '+d.updated;}
  else if(d.status==='error'){head.classList.add('scanning');$('#updtxt').textContent='error';}
  else{head.classList.add('scanning');$('#updtxt').textContent='scanning…';}
  if(d.status!=='ok'){return;}
  const c=d.claude, x=d.codex;
  let accRows=c.accounts.filter(a=>a.total>0||a.sessions>0).map(a=>`
    <div class=row><span class=nm>${a.name}</span>
      <span class=sub>${a.sessions} sess · ${fmt(a.msgs)} msgs</span>
      <span class=vv>${fmt(a.total)}</span></div>`).join('')||'<div class=row><span class=muted>no logged sessions</span></div>';
  // codex plan bar
  let planHTML='';
  if(x.plan && x.plan.used_percent!=null){
    const p=Math.min(100,x.plan.used_percent);
    const col=p>85?'var(--bad)':p>60?'var(--warn)':'var(--codex)';
    planHTML=`<div class=plan>
      <div class=t><span>${(x.plan.plan_type||'plan').toUpperCase()} weekly limit</span>
        <span>${p}%${x.plan.resets_human?' · resets '+x.plan.resets_human:''}</span></div>
      <div class=bar><span style="width:${p}%;background:${col}"></span></div>
      ${x.plan.secondary_percent!=null?`<div class=t style="margin-top:6px"><span>5-hour limit</span><span>${x.plan.secondary_percent}%</span></div>`:''}
    </div>`;
  }
  $('#app').innerHTML=`
  <div class=card>
    <h2><span class=tag style="background:var(--claude)"></span>Claude — ${c.accounts.filter(a=>a.sessions>0).length} accounts</h2>
    <div class=big>
      <div class=stat><div class=n>${fmt(c.total)}</div><div class=l>total tokens</div></div>
      <div class=stat><div class=n>${fmt(c.today)}</div><div class=l>today</div></div>
      <div class=stat><div class=n>${fmt(c.week)}</div><div class=l>7 days</div></div>
      <div class=stat><div class=n>${money(c.cost)}</div><div class=l>est. api $</div></div>
    </div>
    <div class=rows>${accRows}</div>
  </div>
  <div class=card>
    <h2><span class=tag style="background:var(--codex)"></span>Codex — ${x.sessions} sessions</h2>
    <div class=big>
      <div class=stat><div class=n>${fmt(x.total)}</div><div class=l>total tokens</div></div>
      <div class=stat><div class=n>${fmt(x.today)}</div><div class=l>today</div></div>
      <div class=stat><div class=n>${fmt(x.week)}</div><div class=l>7 days</div></div>
      <div class=stat><div class=n>${money(x.cost)}</div><div class=l>est. api $</div></div>
    </div>
    <div class=row><span class=nm>input</span><span class=v>${fmt(x.cached)} cached</span><span class=vv>${fmt(x.in)}</span></div>
    <div class=row><span class=nm>output</span><span class=v></span><span class=vv>${fmt(x.out)}</span></div>
    ${planHTML}
  </div>
  <div class=card>
    <h2>Combined — last 7 days</h2>
    <div class=big>
      <div class=stat><div class=n>${fmt(c.total+x.total)}</div><div class=l>all tokens</div></div>
      <div class=stat><div class=n>${fmt(c.today+x.today)}</div><div class=l>today</div></div>
      <div class=stat><div class=n>${money(c.cost+x.cost)}</div><div class=l>est. api $</div></div>
    </div>
    ${sparkHTML(d.spark)}
  </div>`;
  $('#foot').innerHTML='Reads local logs across all accounts · $ = rough API-equivalent estimate (subscriptions aren’t billed per token) · auto-refresh 10s';
}
async function tick(){try{const r=await fetch('/data.json',{cache:'no-store'});render(await r.json());}catch(e){}}
tick();setInterval(tick,10000);
</script></body></html>"""


class Handler(BaseHTTPRequestHandler):
    def log_message(self, *a):
        pass

    def do_GET(self):
        if self.path.startswith("/data.json"):
            with SNAP_LOCK:
                body = json.dumps(SNAPSHOT).encode()
            self.send_response(200)
            self.send_header("Content-Type", "application/json")
            self.send_header("Content-Length", str(len(body)))
            self.end_headers()
            self.wfile.write(body)
        else:
            body = PAGE.encode()
            self.send_response(200)
            self.send_header("Content-Type", "text/html; charset=utf-8")
            self.send_header("Content-Length", str(len(body)))
            self.end_headers()
            self.wfile.write(body)


def start_server(port: int) -> int:
    for p in range(port, port + 20):
        try:
            httpd = ThreadingHTTPServer(("127.0.0.1", p), Handler)
        except OSError:
            continue
        threading.Thread(target=httpd.serve_forever, daemon=True).start()
        return p
    raise RuntimeError("no free port")


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--print", action="store_true", dest="print_only")
    ap.add_argument("--port", type=int, default=8787)
    args = ap.parse_args()

    if args.print_only:
        print(json.dumps(scan(), indent=2))
        return

    # initial scan before opening the window so it isn't empty
    global SNAPSHOT
    with SNAP_LOCK:
        SNAPSHOT = scan()
    threading.Thread(target=scan_loop, daemon=True).start()

    port = start_server(args.port)
    url = f"http://127.0.0.1:{port}"
    print(f"Usage tracker serving at {url}")

    try:
        import webview  # type: ignore
        webview.create_window("Claude + Codex Usage", url, width=430, height=690,
                              min_size=(360, 480))
        webview.start()
    except Exception as e:
        print(f"(native window unavailable: {e}) — opening in Safari")
        os.system(f"open -a Safari '{url}'")
        try:
            while True:
                time.sleep(3600)
        except KeyboardInterrupt:
            pass


if __name__ == "__main__":
    main()
