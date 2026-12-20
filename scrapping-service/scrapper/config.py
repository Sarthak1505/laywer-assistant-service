BASE_URL = "https://services.ecourts.gov.in/ecourtindia_v6/"
CASE_STATUS_URL = BASE_URL + "?p=casestatus/index"

WAIT_TIMEOUT_SEC = 20          # how long to wait for an element before giving up
DETAIL_DELAY_SEC = (3, 6)      # random pause between case detail pages (min, max)
COMPLEX_DELAY_SEC = (20, 40)   # random pause before searching the next court complex (min, max)
HEADLESS = False               # True = no browser window (needs automatic CAPTCHA, later)
CAPTCHA_WAIT_SEC = 300         # how long a human has to type the CAPTCHA and click Go (per attempt)
CAPTCHA_ATTEMPTS = 3           # wrong CAPTCHAs allowed per complex before giving up (exit 6)

