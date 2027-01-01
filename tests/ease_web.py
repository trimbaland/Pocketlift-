"""Set-up lines, undo, skip, kept weights, the screen staying on and forgotten workouts, using synthetic data only."""
import json
import os
import threading
import time
from functools import partial
from http.server import ThreadingHTTPServer

from playwright.sync_api import sync_playwright, expect
from coach_web import FAKE_NATIVE, RECENT, saved, session
from smoke_web import KEY, ROOT, QuietHandler, click, state


def main():
    server = ThreadingHTTPServer(("127.0.0.1", 0), partial(QuietHandler, directory=ROOT / "web"))
    threading.Thread(target=server.serve_forever, daemon=True).start()
    errors = []
    try:
        with sync_playwright() as p:
            launch = {"args": ["--no-sandbox"]}
            if os.getenv("CHROMIUM_PATH"):
                launch["executable_path"] = os.environ["CHROMIUM_PATH"]
            browser = p.chromium.launch(**launch)

            def open_with(data, queue=(), clock=False):
                page = browser.new_context(viewport={"width": 360, "height": 780}, is_mobile=True, has_touch=True).new_page()
                page.set_default_timeout(5000)
                page.on("pageerror", lambda error: errors.append(str(error)))
                page.on("dialog", lambda dialog: dialog.accept())
                page.add_init_script(f"localStorage.getItem({json.dumps(KEY)})||localStorage.setItem({json.dumps(KEY)},{json.dumps(json.dumps(data))})")
                page.add_init_script(FAKE_NATIVE % json.dumps(list(queue)) + "PocketNative.awake=on=>{fake.awake=on};PocketNative.dim=on=>{fake.dim=on};PocketNative.glow=()=>{fake.glow=(fake.glow||0)+1};")
                if clock:
                    page.clock.install()
                page.goto(f"http://127.0.0.1:{server.server_port}")
                return page

            def log(page):
                page.wait_for_timeout(650)  # a double tap is ignored
                page.locator('[data-action="log"]').click()

            earned = [session("A", "hip", 25, [10, 10, 10, 10], RECENT)]
            native = lambda page, i: page.evaluate(f"fake.snap.workouts.A.items[{i}]")

            # Keeping the old weight holds everywhere, with the reps that fit it, and only for this workout.
            page = open_with(saved(earned, {"hip": 25, "flat": 20, "crunch": 30}))
            assert native(page, 0)["status"] == "up"
            hip = native(page, 0)
            assert hip["change"] == "Add 2.5 kg each side" and hip["was"] == 25 and hip["plates"].endswith("each side"), hip
            assert native(page, 2)["change"] == "" and native(page, 2)["plates"] == ""
            click(page, "start-session")
            page.locator('[data-action="start-go"]:not([data-accept])').click()
            assert native(page, 0)["change"] == ""
            hip = native(page, 0)
            assert hip["status"] == "beat" and hip["target"] == 25 and hip["targets"] == [10] * 4, hip
            what = page.locator(".logdock .what")
            expect(what).to_contain_text("goal 10 reps")
            expect(what).to_contain_text("back on bench")
            assert hip["kit"] and hip["side"] == "" and native(page, 4)["side"] == "each side"

            # Undo takes back the set just logged, rest included.
            expect(page.locator(".undoset")).to_have_count(0)
            log(page)
            expect(what).not_to_contain_text("back on bench")
            page.locator(".undoset").click()
            assert state(page)["draft"]["entries"]["hip"] == {} and "rest" not in state(page)["draft"]
            expect(page.locator('[data-action="log"]')).to_contain_text("Log set 1")

            # Typing reps replaces the number shown, and a set that is not logged yet has nothing to undo.
            page.locator('.num[data-action="set-other"]').click()
            expect(page.locator('.modal [data-action="undo-set"]')).to_have_count(0)
            page.wait_for_timeout(120)
            page.keyboard.type("7")
            page.locator('#setform [type="submit"]').click()
            assert state(page)["draft"]["entries"]["hip"]["0"]["reps"] == 7
            for _ in range(3):
                log(page)

            # Skipping one of a pair leaves the other to be done straight through, with its rest.
            page.locator('[data-action="skip"][data-key="flat"]').click()
            expect(page.locator("#ex-A1 .tag")).to_have_text("Skipped")
            expect(page.locator(".top.live")).to_contain_text("4 of 13 sets")
            assert native(page, 1)["sets"] == 0 and native(page, 1)["done"] == []
            log(page)
            expect(page.locator('[data-action="log"]')).to_have_attribute("data-key", "crunch")
            expect(page.locator(".restpill")).to_be_visible()
            page.locator("#ex-A1 .row").click()
            page.locator('[data-action="skip"][data-key="flat"]').click()
            expect(page.locator(".top.live")).to_contain_text("5 of 16 sets")
            assert native(page, 1)["sets"] == 3 and native(page, 1)["done"] == [None] * 3
            page.locator('[data-action="skip"][data-key="flat"]').click()
            click(page, "finish-session")
            data = state(page)
            assert not {"skip", "keep", "rest", "resumed"} & set(data["history"][-1]) and data["weights"]["hip"] == 25, data["history"][-1]
            assert native(page, 1)["sets"] == 3

            # Starting on the watch takes the day's targets, as the watch does.
            now = int(time.time() * 1000)
            start = {"id": 1, "type": "start", "workout": "A", "sid": "w1", "time": now}
            page = open_with(saved(earned, {"hip": 25}), [start])
            assert state(page)["weights"]["hip"] > 25 and state(page)["draft"]["id"] == "w1"
            assert native(page, 0)["change"] == "Add 2.5 kg each side"
            expect(page.locator(".logdock .what")).to_contain_text("Add 2.5 kg each side")
            log(page)
            assert native(page, 0)["change"] == ""
            expect(page.locator(".logdock .what")).not_to_contain_text("Add 2.5")
            late = {"id": "w1", "workout": "A", "started": now, "entries": {}, "keep": True}
            assert state(open_with({**saved(earned, {"hip": 25}), "draft": late}, [start]))["weights"]["hip"] == 25

            # A workout left open: one tap saves it at the time of its last set. An empty one just goes.
            old = now - 26 * 3600000
            left = {"id": "x", "workout": "A", "started": old, "entries": {"hip": {"0": {"done": True, "reps": 8, "weight": 25, "time": old + 60000}}}}
            page = open_with({**saved([], {"hip": 25}), "draft": left})
            expect(page.locator(".modal")).to_contain_text("Workout A is still open")
            click(page, "stale-go")
            page.reload()
            expect(page.locator(".logdock")).to_be_visible()
            expect(page.locator(".modal")).to_have_count(0)
            page = open_with({**saved([], {"hip": 25}), "draft": left})
            click(page, "stale-finish")
            data = state(page)
            assert data["draft"] is None and data["history"][0]["ended"] == old + 60000 and data["activeWorkout"] == "B", data
            page = open_with({**saved([], {"hip": 25}), "draft": {**left, "entries": {}}})
            assert state(page)["draft"] is None and not state(page)["history"]

            # Looking at another day does not change which workout is next, once an hour has passed.
            page = open_with(saved([session("C", "rdl", 25, [8] * 4, RECENT)], {"rdl": 25}, active="D"), clock=True)
            page.locator('[data-action="day"][data-day="A"]').click()
            page.reload()
            assert state(page)["activeWorkout"] == "A"
            page.clock.run_for(3_700_000)
            page.evaluate("document.dispatchEvent(new Event('visibilitychange'))")
            assert state(page)["activeWorkout"] == "D" and "looked" not in state(page)
            expect(page.locator("h1")).to_have_text("Workout D")

            # The screen stays on for five minutes after a touch, only on the workout screen.
            page = open_with(saved([], {"hip": 25}), clock=True)
            assert not page.evaluate("fake.awake")
            click(page, "start-session")
            assert page.evaluate("fake.awake") is True
            page.locator('.navbtn[data-view="settings"]').click()
            assert page.evaluate("fake.awake") is False
            page.locator('.navbtn[data-view="train"]').click()
            assert page.evaluate("fake.awake") is True
            page.clock.run_for(290_000)
            assert page.evaluate("fake.awake") is True
            page.clock.run_for(20_000)
            assert page.evaluate("fake.awake") is False
            page.locator("h1").click()
            assert page.evaluate("fake.awake") is True and page.evaluate("fake.dim") is True
            # The rest counts down once a second, changes nothing else, and lights the screen up when it ends.
            click(page, "log")
            page.evaluate("fake.n=0;new MutationObserver(m=>fake.n+=m.filter(x=>x.type==='childList').length).observe(document.querySelector('#dock'),{childList:true,subtree:true})")
            timer = page.locator("[role=timer]")
            first = timer.inner_text()
            page.clock.run_for(10_000)
            assert timer.inner_text() != first and 8 <= page.evaluate("fake.n") <= 12, page.evaluate("fake.n")
            page.clock.run_for(85_000)
            assert timer.count() == 0 and page.evaluate("fake.glow") == 1
            # Sets logged on the watch mean the phone is not being looked at.
            page.evaluate("fake.queue.push({id:1,type:'set',workout:'A',key:'hip',set:1,reps:8,weight:25,time:Date.now(),restUntil:0});PocketLift.sync()")
            assert page.evaluate("fake.awake") is False and page.evaluate("fake.dim") is False
            page.locator("h1").click()
            assert page.evaluate("fake.awake") is True
            assert page.evaluate("document.documentElement.scrollWidth <= innerWidth")
            assert not errors, errors
            browser.close()
        print("PASS: set-up, undo, skip, kept weights, screen on and forgotten workouts.")
    finally:
        server.shutdown()


if __name__ == "__main__":
    main()
