"""Behaviour tests for the coach, rest timer, damaged data and Android bridge, using synthetic data only."""
import re
import json
import os
import sys
import threading
import time
from functools import partial
from http.server import ThreadingHTTPServer
from pathlib import Path

from playwright.sync_api import sync_playwright, expect
from smoke_web import KEY, ROOT, QuietHandler, click, log_set, state

RECENT = int(time.time() * 1000) - 5 * 86400000  # recent, so the coach does not see a long break
FAKE_NATIVE = """
window.fake = {snap: null, queue: %s, acked: 0};
window.PocketNative = {push: s => fake.snap = JSON.parse(s), events: () => JSON.stringify(fake.queue),
  ack: id => { fake.acked = id; fake.queue = fake.queue.filter(e => e.id > id); }, floating: () => false,
  floatOn: () => false, dark: () => !!window.fakeDark, bars: d => { fake.bars = d; }, setFloat() {}, showPanel() { fake.shown = true; }, pinWidget: () => { fake.pinned = 'full'; return true; }, pinThinWidget: () => { fake.pinned = 'thin'; return true; }, finished() {}};
"""


def session(workout, key, weight, reps, at):
    return {"id": str(at), "workout": workout, "started": at, "ended": at + 1000, "weightsAtEnd": {key: weight},
            "entries": {key: {str(i): {"done": True, "reps": r, "weight": weight, "time": at} for i, r in enumerate(reps)}}}


def saved(history, weights, active="A", **extra):
    return {"schema": "pocketlift-1", "activeWorkout": active, "weights": weights, "steps": {}, "history": history, "draft": None, **extra}


def main():
    server = ThreadingHTTPServer(("127.0.0.1", 0), partial(QuietHandler, directory=ROOT / "web"))
    threading.Thread(target=server.serve_forever, daemon=True).start()
    url = f"http://127.0.0.1:{server.server_port}"
    errors = []
    try:
        with sync_playwright() as p:
            launch = {"args": ["--no-sandbox"]}
            if os.getenv("CHROMIUM_PATH"):
                launch["executable_path"] = os.environ["CHROMIUM_PATH"]
            browser = p.chromium.launch(**launch)

            def open_with(data, native=None):
                page = browser.new_context(viewport={"width": 360, "height": 780}, is_mobile=True, has_touch=True).new_page()
                page.on("pageerror", lambda error: errors.append(str(error)))
                page.on("dialog", lambda dialog: dialog.accept())
                raw = data if isinstance(data, str) else json.dumps(data)
                page.add_init_script(f"if(!sessionStorage.seeded){{localStorage.setItem({json.dumps(KEY)},{json.dumps(raw)});sessionStorage.seeded=1}}")
                if native is not None:
                    page.add_init_script(FAKE_NATIVE % json.dumps(native))
                page.goto(url)
                return page

            def coach(page, card):
                row = page.locator(f"#ex-{card} .row")
                if row.get_attribute("aria-expanded") == "false":
                    row.click()
                return page.locator(f"#ex-{card} .coach")

            hip = lambda *sets, workout="A", weight=60: [session(workout, "hip", weight, r, RECENT + (i + 1) * 100000) for i, r in enumerate(sets)]

            expect(coach(open_with(saved([], {"hip": 60})), "A0")).to_contain_text("Aim for 6+ reps")
            expect(coach(open_with(saved(hip([9, 8, 8, 7]), {"hip": 60})), "A0")).to_contain_text("9/8/8/8")
            expect(coach(open_with(saved(hip([9, 8]), {"hip": 60})), "A0")).to_contain_text("Finish all 4 sets")

            page = open_with(saved(hip([10, 10, 10, 10]), {"hip": 60}))
            expect(coach(page, "A0")).to_contain_text("Go up to 65 kg")
            click(page, "use-target", "hip")
            assert state(page)["weights"]["hip"] == 65
            expect(coach(page, "A0")).to_contain_text("Heavier than last time")

            # An 8-12 lift must not go up at ten reps, as the 6-10 hip thrust does.
            chest = lambda wk, reps, weight: saved([session(wk, "flat", weight, [reps] * 3, RECENT)], {"flat": weight}, wk)
            page = open_with(chest("C", 10, 20))
            expect(coach(page, "C1")).to_contain_text("11/10/10 reps")
            page = open_with(chest("C", 14, 20))
            expect(coach(page, "C1")).to_contain_text("Go up to 22.5 kg")

            stuck = open_with(saved(hip([8, 8, 7, 7], [8, 8, 7, 7], [8, 7, 7, 7]), {"hip": 60}))
            expect(coach(stuck, "A0")).to_contain_text("Reset to 53.75 kg")
            moving = open_with(saved(hip([8, 7, 7, 7], [8, 8, 7, 7], [8, 8, 8, 7]), {"hip": 60}))
            expect(coach(moving, "A0")).to_contain_text("Beat last time")

            # One flat session changes the plan, and a reset leads straight back to the old best.
            flat = open_with(saved(hip([8, 8, 7, 7], [8, 8, 7, 7]), {"hip": 60}), [])
            expect(coach(flat, "A0")).to_contain_text("Don’t stall")
            assert flat.evaluate("fake.snap.workouts.A.items[0].rest") == 150
            log = lambda *rows: [session("A", "hip", w, reps, RECENT + (i + 1) * 100000) for i, (w, reps) in enumerate(rows)]
            tired, fresh = [8, 8, 7, 7], [10, 10, 10, 10]
            back = open_with(saved(log((60, tired), (60, tired), (60, tired), (52.5, fresh)), {"hip": 52.5}))
            expect(coach(back, "A0")).to_contain_text("Go up to 57.5 kg")
            back = open_with(saved(log((60, tired), (60, tired), (60, tired), (55, fresh)), {"hip": 55}))
            expect(coach(back, "A0")).to_contain_text("Back to 60 kg")
            again = open_with(saved(log((60, tired), (60, tired), (60, tired), (55, fresh), (60, tired)), {"hip": 60}))
            expect(coach(again, "A0")).to_contain_text("Beat last time")
            # Tiny steps never slow the lifter down, and big dumbbell jumps are earned with extra reps.
            micro = saved(log((25, fresh)), {"hip": 25})
            micro["steps"], micro["equip"] = {"hip": 0.25}, 1
            expect(coach(open_with(micro), "A0")).to_contain_text("Go up to 27.5 kg")
            db = lambda reps: saved([session("C", "lunge", 10, [reps] * 3, RECENT)], {"lunge": 10}, "C")
            expect(coach(open_with(db(12)), "C3")).to_contain_text("Reach 16 on every set")
            expect(coach(open_with(db(16)), "C3")).to_contain_text("Go up to 12.5 kg")

            # This gym: a 6 kg cable stack. Old guesses are corrected once, later choices are kept.
            one = lambda key, wk, w, *rows: [session(wk, key, w, x, RECENT + (i + 1) * 100000) for i, x in enumerate(rows)]
            old = saved(one("row", "C", 60, [12] * 3), {"row": 60}, "C")
            old["steps"] = {"row": 2.5, "hip": 0.25}
            page = open_with(old)
            assert "row" not in state(page)["steps"] and "hip" not in state(page)["steps"]
            row_c = page.evaluate("[...document.querySelectorAll('.cardex')].findIndex(x => /Row/.test(x.textContent))")
            expect(coach(page, f"C{row_c}")).to_contain_text("Go up to 66 kg")
            kept = saved([], {"row": 72}, "C", equip=1)
            kept["steps"] = {"row": 2.5}
            assert state(open_with(kept))["steps"]["row"] == 2.5
            # A 100% jump is never suggested, however many reps are logged.
            side = open_with(saved(one("lateral", "A", 6, [30] * 3), {"lateral": 6}))
            expect(coach(side, "A4")).to_contain_text("Slow it down")
            # Started too heavy: lighten once it is clear, but allow one rough session after moving up.
            expect(coach(open_with(saved(hip([4, 4, 3, 3]), {"hip": 60})), "A0")).to_contain_text("Build from")
            kick = open_with(saved(one("rear", "D", 18, [9] * 2), {"rear": 18}, "D"))
            expect(coach(kick, "D5")).to_contain_text("Beat last time")
            rough = open_with(saved(log((55, fresh), (60, [6, 5, 5, 4])), {"hip": 60}))
            expect(coach(rough, "A0")).to_contain_text("Beat last time")

            # Earned weight is offered at the start, and an easy set prompts more straight away.
            page = open_with(saved(log((60, fresh)), {"hip": 60}))
            click(page, "start-session")
            expect(page.locator(".modal")).to_contain_text("60 → 65 kg")
            click(page, "start-go", extra="[data-accept]")
            assert state(page)["weights"]["hip"] == 65 and state(page)["draft"]
            click(page, "set-other", "hip")
            click(page, "close")
            page = open_with(saved([], {"hip": 60}))
            click(page, "start-session")
            assert page.locator(".modal").count() == 0
            click(page, "set", "hip", '[data-i="0"]')
            log_set(page, "hip", 10)
            expect(page.locator(".coach")).to_have_count(0)
            page = open_with(saved(log((60, [9, 9, 9, 9])), {"hip": 60}))
            click(page, "start-session")
            log_set(page, "hip", 13)
            expect(page.locator(".coach.up")).to_contain_text("Too light")
            click(page, "use-target", "hip")
            assert state(page)["weights"]["hip"] == 65

            # One tap logs a set with reps, the rest timer starts, and the review compares sessions.
            page = open_with(saved(hip([9, 8, 8, 7]), {"hip": 60}))
            click(page, "start-session")
            for i, reps in enumerate([9, 8, 8, 8]):
                assert page.locator('#dock [data-action="set-other"]').inner_text().split()[0] == str(reps)
                log_set(page, "hip", reps)
                expect(page.locator(".restpill")).to_be_visible()
            expect(page.locator("#ex-A1")).to_have_class(re.compile(r"\bopen\b"))
            click(page, "rest-skip")
            expect(page.locator(".restpill")).to_have_count(0)
            click(page, "finish-session")
            expect(page.locator(".review")).to_contain_text("+1 rep")
            assert "rest" not in state(page)["history"][-1]

            # Supersets: no rest after the first half, rest after the second.
            page = open_with(saved([], {}, "B"))
            click(page, "start-session")
            log_set(page, "incline", 8)
            expect(page.locator(".restpill")).to_have_count(0)
            log_set(page, "pulldown", 8)
            expect(page.locator(".restpill")).to_be_visible()

            # Progress, deleting one session, saving a backup file, and a forgotten session.
            page = open_with(saved(hip([8, 8, 8, 8], [9, 9, 9, 9]), {"hip": 60}))
            click(page, "nav", extra='[data-view="history"]')
            expect(page.locator(".liftrow")).to_contain_text("↑ 3%")
            click(page, "lift", "hip")
            expect(page.locator(".trend")).to_be_visible()
            click(page, "close")
            click(page, "delete-session")
            assert [x["id"] for x in state(page)["history"]] == [str(RECENT + 100000)]
            click(page, "nav", extra='[data-view="settings"]')
            with page.expect_download() as got:
                click(page, "share-backup")
            assert json.loads(Path(got.value.path()).read_text())["weights"]["hip"] == 60
            old = saved([], {"hip": 60})
            old["draft"] = {"id": "x", "workout": "A", "started": 1000, "entries": {"hip": {"0": {"done": True, "reps": 8, "weight": 60, "time": 9000}}}}
            page = open_with(old)
            click(page, "stale-go")
            click(page, "finish-session")
            assert state(page)["history"][0]["ended"] == 9000
            page = open_with(saved([], {}))
            click(page, "start-session")
            click(page, "finish-session")
            assert state(page)["draft"] is None and state(page)["history"] == []

            # Body: trend, pace, combined insight, goal, editing, and old backups never erase weigh-ins.
            page = open_with(saved([], {}))
            click(page, "nav", extra='[data-view="body"]')
            page.locator("#bodykg").fill("82.4")
            page.locator("#bodywaist").fill("88")
            page.locator("#bodyform button[type=submit]").click()
            assert [(x["kg"], x["waist"]) for x in state(page)["body"]] == [(82.4, 88)]
            expect(page.locator(".insight")).to_contain_text("Building your trend")
            click(page, "weigh", extra='[data-by="0.1"]')
            page.locator("#bodyform button[type=submit]").click()
            assert [x["kg"] for x in state(page)["body"]] == [82.5]

            day = 86400000
            now = page.evaluate("Date.now()")
            iso = lambda ago: page.evaluate("d=>{const t=new Date(Date.now()-d*864e5);return `${t.getFullYear()}-${String(t.getMonth()+1).padStart(2,'0')}-${String(t.getDate()).padStart(2,'0')}`}", ago)
            weigh = lambda per_week: [{"date": iso(ago), "kg": round(80 + per_week * -ago / 7, 1)} for ago in range(28, -1, -2)]
            stronger = [session("A", "hip", w, [8, 8, 8, 8], now - ago * day) for w, ago in ((60, 30), (62.5, 10))]
            weaker = [session("A", "hip", w, [8, 8, 8, 8], now - ago * day) for w, ago in ((60, 30), (55, 10))]
            for rate, history, title in ((-0.4, stronger, "Lighter and stronger"), (-0.4, weaker, "both falling"), (-1.2, stronger, "Losing quickly"),
                                         (0, stronger, "Weight is steady"), (0.4, stronger, "going up")):
                page = open_with(saved(history, {"hip": 60}, body=weigh(rate), bodyGoal=78))
                click(page, "nav", extra='[data-view="body"]')
                expect(page.locator(".insight")).to_contain_text(title)
            page = open_with(saved(stronger, {"hip": 60}, body=weigh(-0.4), bodyGoal=78))
            click(page, "nav", extra='[data-view="body"]')
            expect(page.locator(".stats")).to_contain_text("−0.4")
            expect(page.locator('[data-action="body-goal"]')).to_contain_text("weeks at this pace")
            page.locator("[data-chart]").click(position={"x": 60, "y": 60})
            expect(page.locator(".read")).to_contain_text("trend")
            click(page, "body-edit")
            click(page, "body-delete")
            assert len(state(page)["body"]) == 14
            click(page, "nav", extra='[data-view="settings"]')
            click(page, "import")
            page.locator("#restoretext").fill(json.dumps(saved([], {"hip": 40})))
            click(page, "restore-text")
            assert len(state(page)["body"]) == 14 and state(page)["weights"]["hip"] == 40
            click(page, "nav", extra='[data-view="settings"]')
            click(page, "theme", extra='[data-theme="dark"]')
            assert page.evaluate("document.documentElement.dataset.theme") == "dark"

            # A backup carried by a private build fills gaps once and never overwrites the phone.
            # The workout shown goes to the one after the last session (B after A), as someone may only have been looking at A.
            carried = saved([], {"hip": 25, "row": 72}, "D", steps={"hip": 0.25})
            hook = "window.PocketNative.bundled = () => " + json.dumps(json.dumps(carried)) + ";"
            for mine, expected, day_open in ((saved([], {}), 25, "D"), (saved(hip([8, 8, 8, 8]), {"hip": 60}), 60, "B")):
                page = open_with(mine, [])
                page.add_init_script(hook)
                page.reload()
                data = state(page)
                assert data["weights"] == {"hip": expected, "row": 72} and data["activeWorkout"] == day_open, data
                assert len(data["history"]) == len(mine["history"])
            page.evaluate("k => { const s = JSON.parse(localStorage.getItem(k)); s.weights = {}; s.history = []; localStorage.setItem(k, JSON.stringify(s)); }", KEY)
            page.reload()
            assert "hip" not in state(page)["weights"], "A carried backup must only be used once"

            # An empty app takes a carried backup whole, settings included.
            whole = {**saved(hip([8, 8, 8, 8]), {"hip": 60, "rear": 6}, "C"), "plates": [10, 2.5], "guess": ["rear"], "bodyGoal": 70,
                     "plan": {"v": 2, "focus": ["back"], "days": 3, "short": True, "extra": {}, "set": True}, "savedAt": "2026-02-02"}
            page = browser.new_context().new_page()
            page.add_init_script(FAKE_NATIVE % "[]" + "window.PocketNative.bundled = () => " + json.dumps(json.dumps(whole)) + ";")
            page.goto(url)
            data = state(page)
            for field in ("history", "weights", "plates", "guess", "bodyGoal", "plan", "activeWorkout"):
                assert data[field] == whole[field], (field, data[field])

            # An app that only has the older part gets the missing session and weigh-in, and keeps its own version of the rest.
            old, new = session("A", "hip", 60, [8, 8], 1767000000000), session("B", "row", 72, [8, 8], 1767200000000)
            mine = saved([old], {"hip": 62.5}, "B", body=[{"date": "2026-01-01", "kg": 80}])
            carried = saved([{**old, "entries": {}}, new], {"hip": 60, "row": 72}, "C", body=[{"date": "2026-01-01", "kg": 99}, {"date": "2026-01-08", "kg": 79}])
            page = open_with(mine, [])
            page.add_init_script("window.PocketNative.bundled = () => " + json.dumps(json.dumps(carried)) + ";")
            page.reload()
            data = state(page)
            assert data["history"] == [old, new] and [x["kg"] for x in data["body"]] == [80, 79], data
            assert data["weights"] == {"hip": 62.5, "row": 72} and data["activeWorkout"] == "C", data

            # Unreadable data is set aside, never overwritten.
            page = open_with('{"schema":"pocketlift-1","history":[{"broken')
            expect(page.locator(".notice")).to_contain_text("set aside")
            assert page.evaluate("localStorage.getItem('pocketlift-damaged-v1')").endswith("broken")

            # Sets logged on the floating panel are recorded once, then acknowledged.
            events = [
                {"id": 1, "type": "set", "workout": "A", "key": "hip", "set": 0, "reps": 9, "weight": 62.5, "time": 1000, "restUntil": 0},
                {"id": 2, "type": "set", "workout": "A", "key": "hip", "set": 1, "reps": 8, "weight": 62.5, "time": 2000, "restUntil": 0},
                {"id": 3, "type": "undo", "workout": "A", "key": "hip", "set": 1, "time": 3000},
                {"id": 4, "type": "set", "workout": "A", "key": "hip", "set": 99, "reps": 8, "weight": 1, "time": 4000},
            ]
            page = open_with(saved([], {"hip": 60}), events)
            data = state(page)
            assert data["draft"]["workout"] == "A" and list(data["draft"]["entries"]["hip"]) == ["0"], data
            assert data["weights"]["hip"] == 62.5
            assert page.evaluate("fake.acked") == 4 and page.evaluate("fake.queue.length") == 0
            click(page, "stale-go")  # those sets carry very old times
            click(page, "float")
            assert page.evaluate("fake.shown")
            page.evaluate("PocketLift.open('A', 4)")
            assert page.evaluate("PocketLift.back()") is False
            click(page, "nav", extra='[data-view="settings"]')
            for action, kind in (("pin-widget", "full"), ("pin-thin-widget", "thin")):
                click(page, action)
                assert page.evaluate("fake.pinned") == kind
            assert page.evaluate("PocketLift.back()") is True
            assert page.evaluate("document.documentElement.scrollWidth <= innerWidth"), "Horizontal overflow"

            # The Java tests read a real snapshot, so both sides stay in step.
            page = open_with(saved(hip([10, 10, 10, 10]), {"hip": 60}), [])
            if len(sys.argv) > 1:
                Path(sys.argv[1]).write_text(json.dumps(page.evaluate("fake.snap")))
            assert not errors, errors
            browser.close()
        print("PASS: coach, body tracking, per-workout ranges, deload, rep logging, rest timer, review, damaged data and Android bridge.")
    finally:
        server.shutdown()


if __name__ == "__main__":
    main()
