"""Travel mode on a controlled clock: exact timing, pause, away, reload, photo session, and gym data left alone."""
import json
import os
import threading
from functools import partial
from http.server import ThreadingHTTPServer

from playwright.sync_api import sync_playwright, expect
from coach_web import FAKE_NATIVE, saved, session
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
            page = p.chromium.launch(**launch).new_context(viewport={"width": 360, "height": 780}, is_mobile=True, has_touch=True).new_page()
            page.on("pageerror", lambda error: errors.append(str(error)))
            page.on("dialog", lambda dialog: dialog.accept())
            gym = saved([session("A", "hip", 60, [9, 9, 9, 9], 100000)], {"hip": 60})
            page.add_init_script(FAKE_NATIVE % "[]" + "PocketNative.awake=on=>{fake.awake=on};")
            page.add_init_script(f"localStorage.getItem({json.dumps(KEY)})||localStorage.setItem({json.dumps(KEY)},{json.dumps(json.dumps(gym))})")
            page.clock.install()
            url = f"http://127.0.0.1:{server.server_port}"
            page.goto(url)
            go = lambda action, extra="": page.locator(f'[data-action="{action}"]{extra}').first.click()
            trip = lambda: state(page)["travel"]

            go("mode", '[data-mode="travel"]')
            expect(page.locator("h1")).to_have_text("Arrival pump")
            for day, count in (("arrival", 4), ("a", 6), ("b", 6), ("c", 6), ("d", 6)):
                go("t-day", f'[data-day="{day}"]')
                assert page.locator(".cardex").count() == count
                assert page.evaluate("document.documentElement.scrollWidth <= innerWidth"), day
            go("t-open", '[data-key="press"]')
            go("t-watch", '[data-key="press"]')
            assert page.locator(".modal img").evaluate("i => i.decode().then(() => i.naturalWidth)") == 560
            go("close")

            # A full 30-minute workout takes exactly 30 minutes.
            go("t-day", '[data-day="a"]')
            go("t-start")
            assert page.evaluate("fake.awake") is True
            expect(page.locator(".phase")).to_contain_text("Warm up")
            page.clock.run_for(181_000)
            expect(page.locator(".player h2")).to_have_text("Slow bodyweight squats")
            assert page.locator(".player img").count() == 1
            box = page.locator(".player img").bounding_box()
            assert abs(box["width"] - box["height"]) < 1, "the picture is cropped"
            page.clock.run_for(40_000)
            expect(page.locator(".player .sub")).to_contain_text("left front")
            page.clock.run_for(1_000)
            go("t-pause")
            assert page.evaluate("fake.awake") is False
            held = page.locator("#tripclock").inner_text()
            page.clock.run_for(600_000)
            assert page.locator("#tripclock").inner_text() == held
            page.reload()
            expect(page.locator("#tripclock")).to_have_text(held)
            go("t-pause")
            page.clock.run_for(1_800_000 - 222_000 - 3_000)
            assert trip()["run"], "finished early"
            page.clock.run_for(6_000)
            expect(page.locator(".modal")).to_contain_text("Travel A done")
            assert [x["day"] for x in trip()["done"]] == ["a"] and trip()["run"] is None and trip()["day"] == "b"
            assert page.evaluate("fake.awake") is False
            go("close")

            # Back and skip, then leaving the phone for a while pauses instead of pretending the workout happened.
            go("t-start")
            go("t-skip")
            expect(page.locator(".player h2")).to_have_text("Floor push-ups")
            go("t-back")
            expect(page.locator(".phase")).to_contain_text("Warm up")
            page.evaluate("Object.defineProperty(document,'hidden',{value:true,configurable:true})")
            page.clock.run_for(1_500_000)
            page.evaluate("Object.defineProperty(document,'hidden',{value:false,configurable:true});document.dispatchEvent(new Event('visibilitychange'))")
            assert trip()["run"]["until"] is None and len(trip()["done"]) == 1
            go("nav", '[data-view="body"]')
            expect(page.locator("#dock")).to_contain_text("Travel B")
            go("mode", '[data-mode="travel"]')
            go("t-end")
            assert trip()["run"] is None

            # Photo session: four touch-ups across 30 minutes.
            go("t-photo")
            page.clock.run_for(361_000)
            expect(page.locator(".insight")).to_contain_text("Shoulders")
            go("t-touch")
            expect(page.locator(".insight")).to_have_count(0)
            page.clock.run_for(1_441_000)
            assert trip()["photo"] is None

            # The gym side is exactly as it was, and an old backup does not erase travel sessions.
            go("mode", '[data-mode="gym"]')
            data = state(page)
            assert data["history"] == gym["history"] and data["weights"] == gym["weights"] and data["draft"] is None
            go("nav", '[data-view="history"]')
            expect(page.locator("#app")).to_contain_text("Travel A · 30 min")
            go("nav", '[data-view="settings"]')
            go("import")
            page.locator("#restoretext").fill(json.dumps(gym))
            go("restore-text")
            assert len(trip()["done"]) == 1
            assert not errors, errors
        print("PASS: travel workouts, exact timing, pause, reload, time away, photo session and gym data untouched.")
    finally:
        server.shutdown()


if __name__ == "__main__":
    main()
