"""Behaviour tests for the coach, rest timer, damaged data and Android bridge, using synthetic data only."""
import json
import os
import sys
import threading
from functools import partial
from http.server import ThreadingHTTPServer
from pathlib import Path

from playwright.sync_api import sync_playwright, expect
from smoke_web import KEY, ROOT, QuietHandler, click, state

FAKE_NATIVE = """
window.fake = {snap: null, queue: %s, acked: 0};
window.PocketNative = {push: s => fake.snap = JSON.parse(s), events: () => JSON.stringify(fake.queue),
  ack: id => { fake.acked = id; fake.queue = fake.queue.filter(e => e.id > id); }, floating: () => false,
  floatOn: () => false, setFloat() {}, showPanel() { fake.shown = true; }, pinWidget: () => true, finished() {}};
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

            coach = lambda page, card: page.locator(f"#ex-{card} .coach")
            hip = lambda *sets, workout="A", weight=60: [session(workout, "hip", weight, r, (i + 1) * 100000) for i, r in enumerate(sets)]

            expect(coach(open_with(saved([], {"hip": 60})), "A0")).to_contain_text("Aim for 6+ reps")
            expect(coach(open_with(saved(hip([9, 8, 8, 7]), {"hip": 60})), "A0")).to_contain_text("9/8/8/8")
            expect(coach(open_with(saved(hip([9, 8]), {"hip": 60})), "A0")).to_contain_text("Finish all 4 sets")

            page = open_with(saved(hip([10, 10, 10, 10]), {"hip": 60}))
            expect(coach(page, "A0")).to_contain_text("Go up to 60.5 kg")
            click(page, "use-target", "hip")
            assert state(page)["weights"]["hip"] == 60.5
            expect(coach(page, "A0")).to_contain_text("Heavier than last time")

            # Workout C prescribes 8-12, so ten reps must not trigger more weight there.
            page = open_with(saved(hip([10, 10, 10], workout="C"), {"hip": 60}, "C"))
            expect(coach(page, "C1")).to_contain_text("11/10/10")
            page = open_with(saved(hip([12, 12, 12], workout="C"), {"hip": 60}, "C"))
            expect(coach(page, "C1")).to_contain_text("Go up to 60.5 kg")

            stuck = open_with(saved(hip([8, 8, 7, 7], [8, 8, 7, 7], [8, 7, 7, 7]), {"hip": 60}))
            expect(coach(stuck, "A0")).to_contain_text("Reset to 54 kg")
            moving = open_with(saved(hip([8, 7, 7, 7], [8, 8, 7, 7], [8, 8, 8, 7]), {"hip": 60}))
            expect(coach(moving, "A0")).to_contain_text("Beat last time")

            # Two taps log a set with reps, the rest timer starts, and the review compares sessions.
            page = open_with(saved(hip([9, 8, 8, 7]), {"hip": 60}))
            click(page, "start-session")
            for i, reps in enumerate([9, 8, 8, 8]):
                click(page, "set", "hip", f'[data-i="{i}"]')
                expect(page.locator(".restpill")).to_be_visible()
                assert page.locator(".repgrid .target").inner_text() == str(reps)
                click(page, "reps", "hip", f'[data-reps="{reps}"]')
            click(page, "rest-skip")
            expect(page.locator(".restpill")).to_have_count(0)
            click(page, "finish-session")
            expect(page.locator(".review")).to_contain_text("+1 rep")
            assert "rest" not in state(page)["history"][-1]

            # Supersets: no rest after the first half, rest after the second.
            page = open_with(saved([], {}, "B"))
            click(page, "start-session")
            click(page, "set", "incline", '[data-i="0"]')
            expect(page.locator(".restpill")).to_have_count(0)
            click(page, "set", "pulldown", '[data-i="0"]')
            expect(page.locator(".restpill")).to_be_visible()

            # Progress, deleting one session, saving a backup file, and a forgotten session.
            page = open_with(saved(hip([8, 8, 8, 8], [9, 9, 9, 9]), {"hip": 60}))
            click(page, "nav", extra='[data-view="history"]')
            expect(page.locator(".liftrow")).to_contain_text("↑ 3%")
            click(page, "lift", "hip")
            expect(page.locator(".trend")).to_be_visible()
            click(page, "close")
            click(page, "delete-session")
            assert [x["id"] for x in state(page)["history"]] == ["100000"]
            click(page, "nav", extra='[data-view="settings"]')
            with page.expect_download() as got:
                click(page, "share-backup")
            assert json.loads(Path(got.value.path()).read_text())["weights"]["hip"] == 60
            old = saved([], {"hip": 60})
            old["draft"] = {"id": "x", "workout": "A", "started": 1000, "entries": {"hip": {"0": {"done": True, "reps": 8, "weight": 60, "time": 9000}}}}
            page = open_with(old)
            click(page, "finish-session")
            assert state(page)["history"][0]["ended"] == 9000
            page = open_with(saved([], {}))
            click(page, "start-session")
            click(page, "finish-session")
            assert state(page)["draft"] is None and state(page)["history"] == []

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
            click(page, "float")
            assert page.evaluate("fake.shown")
            page.evaluate("PocketLift.open('A', 4)")
            assert page.evaluate("PocketLift.back()") is False
            click(page, "nav", extra='[data-view="settings"]')
            assert page.evaluate("PocketLift.back()") is True
            assert page.evaluate("document.documentElement.scrollWidth <= innerWidth"), "Horizontal overflow"

            # The Java tests read a real snapshot, so both sides stay in step.
            page = open_with(saved(hip([10, 10, 10, 10]), {"hip": 60}), [])
            if len(sys.argv) > 1:
                Path(sys.argv[1]).write_text(json.dumps(page.evaluate("fake.snap")))
            assert not errors, errors
            browser.close()
        print("PASS: coach, per-workout ranges, deload, rep logging, rest timer, review, damaged data and Android bridge.")
    finally:
        server.shutdown()


if __name__ == "__main__":
    main()
