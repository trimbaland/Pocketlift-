"""Goals, weekly sets, added sets, effort, pain and long breaks, using synthetic data only."""
import json
import os
import re
import sys
import threading
import time
from functools import partial
from http.server import ThreadingHTTPServer
from pathlib import Path

from playwright.sync_api import sync_playwright, expect
from coach_web import FAKE_NATIVE, saved, session
from smoke_web import KEY, ROOT, QuietHandler, click, state

DAY = 86400000
NOW = int(time.time() * 1000)


def main():
    server = ThreadingHTTPServer(("127.0.0.1", 0), partial(QuietHandler, directory=ROOT / "web"))
    threading.Thread(target=server.serve_forever, daemon=True).start()
    url = f"http://127.0.0.1:{server.server_port}"
    shots = Path(sys.argv[1]) if len(sys.argv) > 1 else None
    errors = []
    try:
        with sync_playwright() as p:
            launch = {"args": ["--no-sandbox"]}
            if os.getenv("CHROMIUM_PATH"):
                launch["executable_path"] = os.environ["CHROMIUM_PATH"]
            browser = p.chromium.launch(**launch)

            def open_with(data, scheme="light"):
                page = browser.new_context(viewport={"width": 360, "height": 780}, device_scale_factor=2, is_mobile=True, has_touch=True, color_scheme=scheme).new_page()
                page.on("pageerror", lambda error: errors.append(str(error)))
                page.on("dialog", lambda dialog: dialog.accept())
                page.add_init_script(f"if(!sessionStorage.seeded){{localStorage.setItem({json.dumps(KEY)},{json.dumps(json.dumps(data))});sessionStorage.seeded=1}}")
                page.add_init_script(FAKE_NATIVE % "[]")
                page.goto(url)
                return page

            def shot(page, name):
                assert page.evaluate("document.documentElement.scrollWidth <= innerWidth"), f"{name}: horizontal overflow"
                if shots:
                    page.wait_for_timeout(300)
                    page.screenshot(path=shots / f"{name}.png")

            def hip(*rows, **last):
                """(days ago, weight, reps) per session; keyword fields go on the last set of the last one."""
                out = [session("A", "hip", w, reps, NOW - days * DAY) for days, w, reps in rows]
                if last:
                    sets = out[-1]["entries"]["hip"]
                    sets[str(len(sets) - 1)].update(last)
                return out

            def plan(history, weight=60):
                page = open_with(saved(history, {"hip": weight}))
                item = page.evaluate("fake.snap.workouts.A.items[0]")
                page.close()
                return item

            # Effort: plenty left earns weight two reps sooner; without it the same reps do not.
            assert plan(hip((5, 60, [8, 8, 8, 8])))["status"] == "beat"
            easy = plan(hip((5, 60, [8, 8, 8, 8]), rir=3))
            assert easy["status"] == "up" and easy["target"] > 60, easy
            assert plan(hip((5, 60, [8, 8, 8, 8]), rir=1))["status"] == "beat"
            flat = [(d, 60, [7, 7, 7, 7]) for d in (15, 10, 5)]
            assert plan(hip(*flat))["status"] == "deload"
            assert "Push closer" in plan(hip(*flat, rir=3))["title"], "Easy sets are not a plateau"

            # Pain: lighter even after a top score, and the coach never returns to the painful weight by itself.
            hurt = plan(hip((5, 60, [10, 10, 10, 10]), pain=True))
            assert hurt["status"] == "deload" and hurt["target"] < 60 and "hurt" in hurt["coach"], hurt
            later = hip((10, 60, [8, 8, 8, 8]), pain=True) + hip((5, 55, [9, 9, 9, 9]))
            assert plan(later, 55)["target"] == 55

            # Time off: over three weeks away from the gym starts lighter. Travel mode never changes the coach.
            old = hip((30, 60, [10, 10, 10, 10]))
            assert plan(old)["target"] < 60
            page = open_with(saved(old, {"hip": 60}, travel={"day": "a", "done": [{"day": "a", "at": NOW - 5 * DAY, "min": 30}]}))
            assert page.evaluate("fake.snap.workouts.A.items[0].target") < 60
            page = open_with(saved(old, {"hip": 60}))
            click(page, "start-session")
            expect(page.locator(".modal")).to_contain_text("Start lighter today")

            # Goals start from the plan, are confirmed once and survive a reload. Weights and history are untouched.
            data = saved(hip((5, 60, [9, 8, 8, 8])), {"hip": 60})
            page = open_with(data)
            expect(page.locator("#goalprompt")).to_contain_text("whole body evenly")
            shot(page, "1-goal-question")
            click(page, "goals", extra='[data-v="yes"]')
            page.reload()
            expect(page.locator("#goalprompt")).to_have_count(0)
            assert state(page)["weights"] == {"hip": 60} and len(state(page)["history"]) == 1

            # Four workouts a week cover every muscle. Three leave hamstrings just short.
            click(page, "nav", extra='[data-view="history"]')
            expect(page.locator("#gaps .fix")).to_have_count(0)
            click(page, "days", extra='[data-d="3"]')
            expect(page.locator("#gaps .fix")).to_have_count(1)
            expect(page.locator("#gaps")).to_contain_text("Hamstrings: 3 sets a week")
            page.locator("#goals").scroll_into_view_if_needed()
            shot(page, "2-goals")
            page.locator("#gaps").evaluate("e => e.scrollIntoView()")
            shot(page, "3-plan-gaps")

            # An added set reaches the workout, the totals and the widget's snapshot, and can be removed.
            click(page, "sets", extra='[data-slot="C:rdl"]')
            assert state(page)["plan"]["extra"] == {"C:rdl": 1}
            rdl = page.evaluate("fake.snap.workouts.C.items[0]")
            assert rdl["sets"] == 5 and len(rdl["done"]) == 5 and len(rdl["targets"]) == 5, rdl
            page.reload()
            assert page.evaluate("fake.snap.workouts.C.items[0].sets") == 5
            click(page, "nav", extra='[data-view="history"]')
            click(page, "sets", extra='[data-by="-1"]')
            assert page.evaluate("fake.snap.workouts.C.items[0].sets") == 4

            # Goals change what the plan is measured against, three at most.
            click(page, "focus-muscle", extra='[data-m="chest"]')
            expect(page.locator("#gaps .fix").first).to_contain_text("Chest: 7.5 sets a week")
            for muscle in ("back", "delts", "glutes"):
                click(page, "focus-muscle", extra=f'[data-m="{muscle}"]')
            assert state(page)["plan"]["focus"] == ["chest", "back", "delts"]
            click(page, "days", extra='[data-d="2"]')
            expect(page.locator("#gaps")).to_contain_text("Back: 6.5 sets a week")

            # The effort question comes after the last set only, and is optional.
            page = open_with(saved([], {"hip": 60}))
            click(page, "start-session")
            for i in range(4):
                expect(page.locator(".feel")).to_have_count(0)
                click(page, "reps", "hip", f'[data-i="{i}"][data-reps="8"]')
            expect(page.locator(".feel")).to_have_count(1)
            expect(page.locator(".feel")).to_contain_text("Hip thrust, last set")
            page.wait_for_timeout(2100)
            shot(page, "4-effort")
            click(page, "feel", extra='[data-v="3"]')
            expect(page.locator(".feel")).to_have_count(0)
            sets = state(page)["draft"]["entries"]["hip"]
            assert sets["3"]["rir"] == 3 and "rir" not in sets["0"]
            click(page, "focus", "hip")
            click(page, "set", "hip", '[data-i="1"]')
            page.locator("#setpain").check()
            page.locator("#setform button[type=submit]").click()
            assert state(page)["draft"]["entries"]["hip"]["1"]["pain"] is True
            assert state(page)["draft"]["entries"]["hip"]["1"]["reps"] == 8

            # Goals travel in a backup, are kept when an older backup has none, and odd values are cleaned.
            def restore(page, backup):
                click(page, "nav", extra='[data-view="settings"]')
                click(page, "import")
                page.locator("#restoretext").fill(json.dumps(backup))
                click(page, "restore-text")
            page = open_with(saved([], {}, plan={"v": 2, "focus": ["back"], "days": 3, "extra": {}, "set": True}))
            restore(page, saved([], {"hip": 40}))
            assert state(page)["plan"]["focus"] == ["back"]
            restore(page, saved([], {}, plan={"v": 2, "focus": ["<b>", "__proto__", "abs"], "days": 99, "extra": {"C:rdl": 40, "Z:x": 1}}))
            assert state(page)["plan"] == {"v": 2, "focus": ["abs"], "days": 4, "short": False, "extra": {"C:rdl": 1}, "set": False}

            # Moving to the rebalanced plan: added sets it now includes are dropped, chosen goals stay, and nothing logged changes.
            before = hip((5, 60, [9, 8, 8, 8]))
            old_d = session("D", "kickback", 12, [15, 15], NOW - 6 * DAY)
            old_d["entries"]["finish"] = {"0": {"done": True, "reps": 18, "weight": 6, "time": NOW - 6 * DAY}}
            page = open_with(saved([old_d] + before, {"hip": 60, "kickback": 12}, plan={"focus": ["glutes", "chest"], "days": 3, "extra": {"C:rdl": 1, "A:crunch": 2}, "set": True}))
            assert state(page)["plan"] == {"v": 2, "focus": ["glutes", "chest"], "days": 3, "short": False, "extra": {}, "set": True}
            assert state(page)["history"] == [old_d] + before and state(page)["weights"]["kickback"] == 12
            click(page, "nav", extra='[data-view="history"]')
            expect(page.locator(".history-item").last).to_contain_text("Cable Glute Kickback")
            expect(page.locator(".history-item").last).to_contain_text("Finisher")

            # Every exercise in the plan has a picture and a movement guide.
            page = open_with(saved([], {}, "D"))
            click(page, "focus", "rear")
            page.locator("#ex-D5").scroll_into_view_if_needed()
            shot(page, "6-rear-fly")
            for key in ("overhead", "rear"):
                if not page.locator(f'[data-action="lightbox"][data-key="{key}"]').count():
                    click(page, "focus", key)
                click(page, "lightbox", key)
                page.wait_for_function("document.querySelector('#motion-preview')?.naturalWidth > 0")
                shot(page, f"7-{key}")
                click(page, "close")

            # The cable machine stops at about 72 kg: ask for reps, never 78 kg. Logging more proves the limit wrong.
            def row(weight, reps):
                page = open_with(saved([session("B", "row", weight, [reps] * 3, NOW - 5 * DAY)], {"row": weight}, "B"))
                item = page.evaluate("fake.snap.workouts.B.items[2]")
                page.close()
                return item
            assert row(66, 12)["target"] == 72
            top = row(72, 12)
            assert top["target"] == 72 and "Heaviest cable weight" in top["title"] and top["targets"][0] == 13, top
            assert row(84, 12)["target"] == 90
            # A working weight above it is enough, for every cable exercise, even with nothing logged there.
            page = open_with(saved([session("B", "row", 72, [12] * 3, NOW - 5 * DAY)], {"row": 72, "pulldown": 78}, "B"))
            assert page.evaluate("fake.snap.workouts.B.items[2].target") == 78

            # A lift that is new to a workout starts from what was done elsewhere.
            page = open_with(saved([session("C", "flat", 20, [10, 10, 9], NOW - 5 * DAY)], {"flat": 20}))
            flat = page.evaluate("fake.snap.workouts.A.items[1]")
            assert flat["targets"] == [9, 9, 9] and "workout C" in flat["coach"], flat

            # Short on time: one set fewer each, remembered, without changing the plan's weekly sets.
            page = open_with(saved(hip((5, 60, [8, 8, 8, 8])), {"hip": 60, "goblet": 20, "flat": 17.5}))
            def minutes():
                out = []
                for day in "BCDA":
                    click(page, "day", extra=f'[data-day="{day}"]')
                    out.append(int(re.search(r"about (\d+) min", page.locator("#app").inner_text()).group(1)))
                return out
            assert max(minutes()) <= 40
            click(page, "short", extra='[data-v="1"]')
            assert max(minutes()) <= 30
            click(page, "nav", extra='[data-view="history"]')
            expect(page.locator("#gaps .fix")).to_have_count(0)
            click(page, "nav", extra='[data-view="train"]')
            page.reload()
            assert [x["sets"] for x in page.evaluate("fake.snap.workouts.A.items")] == [3, 2, 2, 2, 2]
            shot(page, "8-short")
            click(page, "start-session")
            for i in range(3):
                click(page, "reps", "hip", f'[data-i="{i}"][data-reps="10"]')
            click(page, "rest-skip")
            click(page, "finish-session")
            click(page, "close")
            assert state(page)["history"][-1]["short"] is True
            click(page, "nav", extra='[data-view="train"]')
            click(page, "day", extra='[data-day="A"]')
            click(page, "short", extra='[data-v="0"]')
            up = page.evaluate("fake.snap.workouts.A.items[0]")
            assert up["status"] == "up" and up["sets"] == 4, up
            # Sets already logged stay visible when short is chosen halfway through.
            page = open_with(saved([], {"hip": 60}))
            click(page, "start-session")
            for i in range(4):
                click(page, "reps", "hip", f'[data-i="{i}"][data-reps="8"]')
            click(page, "short", extra='[data-v="1"]')
            assert page.evaluate("fake.snap.workouts.A.items.map(x=>x.sets)") == [4, 2, 2, 2, 2]

            # Weights are plates only. The picture adds up to the weight, and uses at most two 15s.
            def load(page, key):
                box = page.locator(f'.cardex:has([data-key="{key}"]) .plates')
                if not box.count():
                    click(page, "focus", key)
                return box.locator("div").inner_text().split()
            for key, weight, want in [("hip", 17.5, ["15", "2.5"]), ("hip", 40, ["15", "10", "×2", "2.5", "×2"]), ("flat", 32.5, ["10", "2.5", "×2", "1.25"]), ("goblet", 20, ["10"])]:
                page = open_with(saved([], {key: weight}))
                assert load(page, key) == want, (key, weight, load(page, key))
            page = open_with(saved([], {"hip": 36}))
            load(page, "hip")
            expect(page.locator("#ex-A0 .plates")).to_contain_text("Closest is 35 kg")
            page = open_with(saved([], {"hip": 60}))
            load(page, "hip")
            expect(page.locator("#ex-A0 .plates")).to_contain_text("Each side of the bar")
            page.locator("#ex-A0 .plates").evaluate("e => e.scrollIntoView({block: 'center'})")
            shot(page, "9-plates")
            click(page, "focus", "lateral")
            expect(page.locator("#ex-A4 .plates")).to_have_count(0)
            click(page, "nav", extra='[data-view="settings"]')
            page.locator('[data-action="plate"]').first.scroll_into_view_if_needed()
            click(page, "plate", extra='[data-p="10"]')
            assert state(page)["plates"] == [15, 2.5, 1.25]
            page.reload()
            assert state(page)["plates"] == [15, 2.5, 1.25], "Turning 10s off is kept"
            click(page, "nav", extra='[data-view="settings"]')
            click(page, "plate", extra='[data-p="10"]')
            click(page, "plate", extra='[data-p="5"]')
            shot(page, "10-own-plates")
            page.reload()
            assert state(page)["plates"] == [15, 10, 5, 2.5, 1.25] and state(page)["weights"]["hip"] == 60
            click(page, "nav", extra='[data-view="train"]')
            assert load(page, "hip") == ["15", "10", "×2", "5", "×5"]
            restore(page, saved([], {"hip": 40}, plates=["<b>", 5, 999]))
            assert state(page)["plates"] == [5]

            # A pasted list of weigh-ins is added without touching workouts, weights or other weigh-ins. Synthetic numbers.
            keep = saved(hip((5, 60, [9, 8, 8, 8])), {"hip": 60}, body=[{"date": "2020-03-03", "kg": 70, "waist": 80}])
            page = open_with(keep)
            click(page, "nav", extra='[data-view="body"]')
            def paste(text):
                click(page, "body-paste")
                page.locator("#pastelist").fill(text)
                page.locator("#bodypaste button[type=submit]").click()
            paste("3 Mar 2020 - 71.5kg\n31 Feb 2020 70kg")
            assert state(page)["body"] == keep["body"], "One bad line adds nothing"
            click(page, "close")
            shown = time.localtime(time.time() - 40 * 86400)
            ahead = time.localtime(time.time() + 40 * 86400)
            paste(f"3 Mar 2020 - 71.5kg\n\n10 Mar Tues 2020 69kg\n2020-04-01 81cm 69,4 kg\n{shown.tm_mday} {time.strftime('%b', shown)} Tues - 79cm 68.25kg\n{ahead.tm_mday} {time.strftime('%B', ahead)} 77kg".replace("Mar Tues 2020", "Mar 2020 Tues"))
            got = {x["date"]: (x["kg"], x.get("waist")) for x in state(page)["body"]}
            assert got["2020-03-03"] == (71.5, 80) and got["2020-03-10"] == (69, None) and got["2020-04-01"] == (69.4, 81), got
            assert got[time.strftime("%Y-%m-%d", shown)] == (68.3, 79) and len(got) == 5, got
            assert f"{ahead.tm_year - 1}-{time.strftime('%m-%d', ahead)}" in got, got
            assert state(page)["history"] == keep["history"] and state(page)["weights"] == {"hip": 60}
            click(page, "body-paste")
            shot(page, "11-paste")

            # An "add" text fills gaps only, and suggested weights stay marked until they are used.
            keep = saved(hip((5, 60, [9, 8, 8, 8])), {"hip": 60}, body=[{"date": "2020-03-03", "kg": 70}])
            page = open_with(keep)
            extra = {"pocketlift": "add", "weights": {"hip": 20, "flat": 15, "__proto__x": 3}, "suggest": {"crunch": 24, "hip": 5},
                     "body": [{"date": "2020-03-03", "kg": 99}, {"date": "2020-03-10", "kg": 69, "waist": 81}, {"date": "bad", "kg": 1}], "bodyGoal": 65}
            restore(page, extra)
            now = state(page)
            assert now["weights"] == {"hip": 60, "flat": 15, "crunch": 24} and now["guess"] == ["crunch"], now
            assert now["body"] == [{"date": "2020-03-03", "kg": 70}, {"date": "2020-03-10", "kg": 69, "waist": 81}] and now["bodyGoal"] == 65
            assert now["history"] == keep["history"]
            expect(page.locator("#ex-A2")).to_contain_text("try 24 kg")
            click(page, "focus", "crunch")
            expect(page.locator("#ex-A2")).to_contain_text("A suggested start, not from your lifts")
            shot(page, "12-suggested")
            click(page, "add", "crunch")
            assert state(page)["guess"] == [] and state(page)["weights"]["crunch"] == 30
            restore(page, extra)
            assert state(page)["weights"]["crunch"] == 30, "Pasting twice changes nothing"

            # Plates to load are shown before the start, with the coach's change already counted. Cables are left out.
            best = session("A", "flat", 20, [14] * 3, NOW - 4 * DAY)
            page = open_with(saved(hip((5, 25, [10, 10, 10, 10])) + [best], {"hip": 25, "flat": 20, "goblet": 20, "crunch": 30}))
            setup = page.locator("#setup")
            expect(setup.locator(".load")).to_have_count(3)
            expect(setup).to_contain_text("2 weights change today")
            first = setup.locator(".load").nth(0)
            expect(first).to_contain_text("↑ 25 → 27.5 kg")
            expect(first).to_contain_text("Add 2.5 kg to each side")
            expect(first).to_contain_text("55 kg in all, plus the bar")
            assert first.locator(".plates div").inner_text().split() == ["15", "2.5", "×5"], "The dumbbells need all four 10s"
            expect(setup.locator(".load").nth(1)).to_contain_text("Add 2.5 kg to each dumbbell (1.25 on each end)")
            expect(setup.locator(".load").nth(2)).to_contain_text("Change plates after flat press")
            assert state(page)["weights"]["hip"] == 25, "Showing it changes nothing"
            setup.evaluate("e => e.scrollIntoView()")
            shot(page, "13-load-first")
            click(page, "start-session")
            expect(page.locator(".modal")).to_contain_text("Add 2.5 kg to each side")
            shot(page, "14-start")
            click(page, "start-go", extra="[data-accept]")
            expect(page.locator("#setup")).to_have_count(0)
            expect(page.locator("#ex-A1")).to_contain_text("Load 10 + 1.25 each end")
            shot(page, "15-during")
            # Taking the new weight early keeps the warning. Equal dumbbells say so, and nothing new says so too.
            page = open_with(saved(hip((5, 25, [10, 10, 10, 10])), {"hip": 27.5, "flat": 20, "goblet": 20}))
            expect(page.locator("#setup")).to_contain_text("↑ 25 → 27.5 kg")
            expect(page.locator("#setup")).to_contain_text("Same dumbbells as flat press")
            page = open_with(saved(hip((5, 25, [7, 7, 7, 7])), {"hip": 25}))
            expect(page.locator("#setup")).to_contain_text("No weight changes today")
            page = open_with(saved([], {"row": 30}, "B"))
            expect(page.locator("#setup")).to_have_count(0)
            # The first list of sizes had no 10s. It gains them once.
            page = open_with(saved([], {"hip": 25}, plates=[15, 2.5, 1.25]))
            expect(page.locator("#setup .plates div")).to_have_text("1510")

            page = open_with(data, "dark")
            page.evaluate("fakeDark = true")
            page.reload()
            click(page, "goals", extra='[data-v="change"]')
            expect(page.locator("#goals")).to_be_in_viewport()
            shot(page, "5-goals-dark")
            assert not errors, errors
            browser.close()
        print("PASS: rebalanced plan, cable limit, plates to load before the start, short workouts, goals, weekly sets, added sets, effort, pain, long breaks and backups.")
    finally:
        server.shutdown()


if __name__ == "__main__":
    main()
