"""How the app records what a watch sends: live, late, and after a workout was finished elsewhere. Synthetic data only."""
import json
import os
import threading
import time
from functools import partial
from http.server import ThreadingHTTPServer

from playwright.sync_api import sync_playwright, expect
from coach_web import FAKE_NATIVE, saved, session
from smoke_web import KEY, ROOT, QuietHandler, click, state

NOW = int(time.time() * 1000)


def main():
    server = ThreadingHTTPServer(("127.0.0.1", 0), partial(QuietHandler, directory=ROOT / "web"))
    threading.Thread(target=server.serve_forever, daemon=True).start()
    errors, ids = [], iter(range(1, 1000))

    def ev(kind, workout, at, sid, **more):
        return {"id": next(ids), "seq": 1, "type": kind, "workout": workout, "time": at, "sid": sid, **more}

    def logged(workout, key, i, at, sid, reps=9, weight=20):
        return ev("set", workout, at, sid, key=key, set=i, reps=reps, weight=weight, restUntil=0)

    try:
        with sync_playwright() as p:
            launch = {"args": ["--no-sandbox"]}
            if os.getenv("CHROMIUM_PATH"):
                launch["executable_path"] = os.environ["CHROMIUM_PATH"]
            browser = p.chromium.launch(**launch)

            def open_with(data, events):
                page = browser.new_context(viewport={"width": 360, "height": 780}).new_page()
                page.on("pageerror", lambda error: errors.append(str(error)))
                page.on("dialog", lambda dialog: dialog.accept())
                page.add_init_script(f"if(!sessionStorage.seeded){{localStorage.setItem({json.dumps(KEY)},{json.dumps(json.dumps(data))});sessionStorage.seeded=1}}")
                page.add_init_script(FAKE_NATIVE % json.dumps(events) + "PocketNative.watch = () => true;")
                page.goto(f"http://127.0.0.1:{server.server_port}")
                return page

            def send(page, *events):
                page.evaluate("e => { fake.queue.push(...e); PocketLift.sync(); }", list(events))
                assert page.evaluate("fake.queue.length") == 0
                return state(page)

            draft = lambda wk, sid: {"id": sid, "workout": wk, "started": NOW - 60000, "entries": {}}

            # A workout running on the phone, logged from the watch.
            page = open_with(saved([], {"hip": 60}, draft=draft("A", "p1")), [])
            snap = page.evaluate("fake.snap")
            assert snap["sid"] == "p1" and snap["running"] and snap["workouts"]["A"]["items"][1]["unit"] == "kg each", snap
            data = send(page, logged("A", "hip", 0, NOW, "p1", weight=62.5), ev("feel", "A", NOW, "p1", key="hip", set=0, answer="1"))
            assert data["draft"]["entries"]["hip"]["0"]["rir"] == 1 and data["weights"]["hip"] == 62.5, data
            data = send(page, ev("feel", "A", NOW, "p1", key="hip", set=0, answer="pain"))
            assert data["draft"]["entries"]["hip"]["0"]["pain"] is True
            data = send(page, {"id": next(ids), "type": "rest", "restUntil": NOW + 90000, "sid": "p1"})
            assert data["draft"]["rest"]["until"] == NOW + 90000
            data = send(page, ev("finish", "A", NOW + 1000, "p1"))
            assert data["draft"] is None and data["history"][0]["id"] == "p1" and data["history"][0]["ended"] == NOW + 1000, data
            assert data["history"][0]["weightsAtEnd"] == {"hip": 62.5} and "rest" not in data["history"][0] and data["activeWorkout"] == "B"
            expect(page.locator(".modal")).to_contain_text("Workout A done")
            assert page.evaluate("fake.snap.last") == "p1"

            # A set that arrives after finishing joins that record instead of starting a new workout.
            data = send(page, logged("A", "hip", 1, NOW + 500, "p1", weight=62.5))
            assert data["draft"] is None and len(data["history"]) == 1 and len(data["history"][0]["entries"]["hip"]) == 2, data

            # Pairs are named, and the phone follows the watch to the partner and back.
            page = open_with(saved([], {}), [ev("start", "B", NOW, "p3")])
            what = page.locator(".logdock .what")
            expect(page.locator(".pair")).to_have_count(3)
            expect(what).to_contain_text("Then switch: Pulldown")
            send(page, logged("B", "incline", 0, NOW, "p3"))
            expect(what).to_contain_text("Switch now, no rest")
            expect(what).to_contain_text("Then rest 1:30")
            expect(page.locator('[data-action="log"]')).to_have_attribute("data-key", "pulldown")
            page.locator('[data-action="log"]').click()
            expect(page.locator(".toast")).to_contain_text("Next: Incline press")
            expect(page.locator(".restpill")).to_be_visible()
            expect(what).not_to_contain_text("Switch now")
            expect(what).to_contain_text("Then switch: Pulldown")

            # A whole workout done without the phone.
            page = open_with(saved([], {}), [ev("start", "B", NOW - 9000, "w1"), logged("B", "incline", 0, NOW - 8000, "w1"), ev("finish", "B", NOW - 1000, "w1")])
            data = state(page)
            assert data["draft"] is None and data["history"][0]["started"] == NOW - 9000 and data["activeWorkout"] == "C", data

            # Another workout is running on the phone: the watch's one goes to its own record, in date order.
            newer = session("D", "curl", 30, [10], NOW - 5000)
            page = open_with(saved([newer], {"curl": 30}, draft=draft("C", "p2")),
                             [ev("start", "A", NOW - 90000, "w2"), logged("A", "hip", 0, NOW - 80000, "w2"), ev("finish", "A", NOW - 70000, "w2")])
            data = state(page)
            assert data["draft"]["workout"] == "C" and data["draft"]["entries"] == {}, data
            assert [x["workout"] for x in data["history"]] == ["A", "D"] and data["history"][0]["entries"]["hip"]["0"]["reps"] == 9, data

            # The same workout started on both while apart becomes one.
            page = open_with(saved([], {}, draft=draft("A", "p3")), [ev("start", "A", NOW, "w3"), logged("A", "hip", 0, NOW, "w3")])
            data = state(page)
            assert data["draft"]["id"] == "p3" and len(data["draft"]["entries"]["hip"]) == 1 and not data["history"], data

            # Started by mistake: nothing is saved.
            page = open_with(saved([], {}), [ev("start", "B", NOW, "w4"), ev("finish", "B", NOW, "w4")])
            data = state(page)
            assert data["draft"] is None and not data["history"] and data["activeWorkout"] == "B", data
            click(page, "nav", extra='[data-view="settings"]')
            expect(page.locator("#app")).to_contain_text("Galaxy Watch")
            assert not errors, errors
            browser.close()
        print("PASS: watch sets recorded live, late, offline and beside another workout.")
    finally:
        server.shutdown()


if __name__ == "__main__":
    main()
