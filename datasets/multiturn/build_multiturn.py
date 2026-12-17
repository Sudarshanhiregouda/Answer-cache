"""Builds a multi-turn request stream for testing semantic caches.

Every request has an intent (task + subject). Two requests deserve the same cached answer
exactly when their intents match. Follow-ups such as "and in Go?" look identical across
conversations but mean different things, which is the case single-turn caches get wrong.

Usage: python3 build_multiturn.py  -> writes requests.json next to this file.
"""
import json
import random
from pathlib import Path

SEED = 11
N_REQUESTS = 3000

# Programming how-tos: task -> (standalone phrasings with {s}, follow-up phrasings without subject)
CODE_SUBJECTS = ["Python", "Java", "JavaScript", "Go", "Rust", "C#"]
CODE_TASKS = {
    "read_file": (["how do I read a file in {s}", "read a text file line by line in {s}",
                   "{s} code to open and read a file", "what's the way to read a file's contents in {s}?"],
                  ["how do I read a file then?", "ok, and reading a file?", "now show me how to read a file"]),
    "write_file": (["how do I write to a file in {s}", "save a string to a file in {s}",
                    "{s} write text to a file", "how can I create a file and write into it with {s}?"],
                   ["and writing to a file?", "how about writing to a file", "now how do I write a file"]),
    "sort_list": (["how do I sort a list in {s}", "sort an array of numbers in {s}",
                   "{s} sort a list ascending", "what's the simplest way to sort a list in {s}?"],
                  ["and how do I sort a list?", "ok now sorting a list", "what about sorting an array"]),
    "reverse_string": (["how do I reverse a string in {s}", "reverse the characters of a string in {s}",
                        "{s} reverse string", "flip a string backwards in {s}"],
                       ["how do I reverse a string there?", "and reversing a string?", "now reverse a string"]),
    "parse_json": (["how do I parse JSON in {s}", "turn a JSON string into an object in {s}",
                    "{s} parse json", "read JSON data into a structure in {s}"],
                   ["and parsing JSON?", "how would I parse JSON", "now parse a JSON string"]),
    "http_get": (["how do I make an HTTP GET request in {s}", "call a REST API from {s}",
                  "{s} http get example", "fetch a URL in {s}"],
                 ["and making an HTTP request?", "how do I call an API then", "now a GET request"]),
    "current_date": (["how do I get the current date in {s}", "get today's date and time in {s}",
                      "{s} current timestamp", "print the current time in {s}"],
                     ["and getting the current date?", "how do I get the time now", "what about today's date"]),
    "split_string": (["how do I split a string in {s}", "split a string by comma in {s}",
                      "{s} split string into words", "break a sentence into a list of words in {s}"],
                     ["and splitting a string?", "how would I split a string", "now split a string by commas"]),
    "dedupe_list": (["how do I remove duplicates from a list in {s}", "dedupe an array in {s}",
                     "{s} unique values from list", "keep only unique items of a list in {s}"],
                    ["and removing duplicates?", "how do I dedupe a list there", "now get unique items"]),
    "str_to_int": (["how do I convert a string to an integer in {s}", "parse an int from a string in {s}",
                    "{s} string to number", "turn \"42\" into the number 42 in {s}"],
                   ["and converting a string to an int?", "how do I parse a number then", "now string to integer"]),
    "random_number": (["how do I generate a random number in {s}", "random integer between 1 and 10 in {s}",
                       "{s} random number", "pick a random number with {s}"],
                      ["and a random number?", "how do I get a random number there", "what about random numbers"]),
    "key_in_map": (["how do I check if a key exists in a map in {s}", "check whether a dictionary has a key in {s}",
                    "{s} map contains key", "test if a hashmap has some key in {s}"],
                   ["and checking if a key exists?", "how do I check for a key then", "now check a map for a key"]),
}
CODE_SUBJECT_FOLLOWUPS = ["and in {s}?", "what about {s}?", "same thing in {s}", "how about in {s}", "now do it in {s}"]

# Travel questions about cities
CITY_SUBJECTS = ["Tokyo", "Paris", "Mumbai", "New York", "Dubai", "Berlin", "Singapore", "Sydney"]
CITY_TASKS = {
    "best_time": (["what's the best time of year to visit {s}", "when should I go to {s}",
                   "best month to travel to {s}", "which season is nicest in {s}?"],
                  ["and when is the best time to go?", "what's the best season to visit", "when should I visit then"]),
    "airport": (["which airport do I fly into for {s}", "main airport of {s}",
                 "{s} international airport", "where do flights to {s} land?"],
                ["and which airport do I fly into?", "what's the main airport", "where do I land"]),
    "currency": (["what currency is used in {s}", "which money do I need in {s}",
                  "{s} local currency", "what do they pay with in {s}?"],
                 ["and what currency do they use?", "which currency is it", "what money do I need there"]),
    "time_zone": (["what time zone is {s} in", "{s} time zone",
                   "what's the UTC offset for {s}", "which timezone does {s} use?"],
                  ["and what time zone is it in?", "what's the time zone there", "which timezone"]),
    "language": (["what language do people speak in {s}", "main language spoken in {s}",
                  "{s} official language", "do I need to know a language other than English in {s}?"],
                 ["and what language do they speak?", "which language is spoken", "what do people speak there"]),
    "metro": (["is there a metro in {s}", "how do I get around {s} by public transport",
               "{s} subway system", "best way to get around {s} without a car"],
              ["and how do I get around?", "is there a metro", "what's public transport like"]),
}
CITY_SUBJECT_FOLLOWUPS = ["and {s}?", "what about {s}?", "same for {s}", "how about {s}", "and for {s}"]

DOMAINS = [
    ("code", CODE_SUBJECTS, CODE_TASKS, CODE_SUBJECT_FOLLOWUPS),
    ("travel", CITY_SUBJECTS, CITY_TASKS, CITY_SUBJECT_FOLLOWUPS),
]


def standalone(rng, tasks, task, subject):
    return rng.choice(tasks[task][0]).format(s=subject)


def build():
    rng = random.Random(SEED)
    requests = []
    for i in range(N_REQUESTS):
        domain, subjects, tasks, subject_followups = rng.choice(DOMAINS)
        task = rng.choice(list(tasks))
        subject = rng.choice(subjects)
        kind = rng.choices(["standalone", "switch_subject", "switch_task"], weights=[2, 1, 1])[0]
        if kind == "standalone":
            context, query = [], standalone(rng, tasks, task, subject)
        elif kind == "switch_subject":
            other = rng.choice([s for s in subjects if s != subject])
            context = [standalone(rng, tasks, task, other)]
            query = rng.choice(subject_followups).format(s=subject)
        else:
            other = rng.choice([t for t in tasks if t != task])
            context = [standalone(rng, tasks, other, subject)]
            query = rng.choice(tasks[task][1])
        if rng.random() < 0.3:
            query = query.lower().rstrip("?")
        requests.append({
            "id": f"r{i + 1:05d}",
            "context": context,
            "query": query,
            "intent": f"{domain}:{task}:{subject}",
            "kind": kind,
        })
    return requests


if __name__ == "__main__":
    reqs = build()
    out = Path(__file__).with_name("requests.json")
    out.write_text(json.dumps(reqs, indent=1, ensure_ascii=False) + "\n")
    intents = {r["intent"] for r in reqs}
    print(f"{len(reqs)} requests, {len(intents)} intents, "
          f"best possible hit rate {1 - len(intents) / len(reqs):.1%}")
