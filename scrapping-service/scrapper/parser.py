from selenium.webdriver.common.by import By

from normalizer import CNR_PATTERN, normalize_date, normalize_name, split_court_and_judge


def _text(element):
    # textContent, not .text: .text returns "" for anything Selenium thinks is hidden
    return element.get_attribute("textContent").strip()


# ---------- Part A: the results list ----------

# What eCourts puts in the results box (<div id="nodata">) when the search really found nothing
NO_RECORDS_TEXT = "record not found"


def says_no_records(results_text):
    """True only for eCourts' own "Record not found". Any other text without a table is
    unknown and must not be read as "this lawyer has no cases here"."""
    return NO_RECORDS_TEXT in " ".join((results_text or "").split()).lower()



def _row_to_case(cell_texts, cnr, view_js):
    # "CS/321/2026" -> "CS", "321", "2026"
    case_type, case_number, case_year = cell_texts[1].rsplit("/", 2)

    # "GYAN PRAKASH KAUSHIKVsSNEHLATA KAUSHIK" -> petitioner, respondent
    parties = cell_texts[2].split("Vs", 1)
    petitioner = normalize_name(parties[0])
    respondent = normalize_name(parties[1]) if len(parties) > 1 else None

    return {
        "cnr": cnr,
        "courtCode": cnr[:6] if cnr else None,   # HRGRA00004132026 -> HRGRA0
        "caseType": case_type,
        "caseNumber": case_number,
        "caseYear": case_year,
        "petitioners": [petitioner] if petitioner else [],
        "respondents": [respondent] if respondent else [],
        "advocate": cell_texts[3],
        "viewJs": view_js,   # internal: the JavaScript the View link runs
    }


def parse_results(results_box):
    """Results table -> one case dict per case row. Returns [] if there's no table."""
    tables = results_box.find_elements(By.TAG_NAME, "table")
    if not tables:
        return []

    cases = []
    for row in tables[0].find_elements(By.TAG_NAME, "tr"):
        cells = row.find_elements(By.TAG_NAME, "td")
        if len(cells) < 5:          # heading rows (court names, column titles)
            continue

        links = row.find_elements(By.CSS_SELECTOR, "a[onclick^='viewHistory']")
        view_js = links[0].get_attribute("onclick") if links else ""
        match = CNR_PATTERN.search(view_js)
        cnr = match.group(0) if match else None

        cases.append(_row_to_case([_text(c) for c in cells], cnr, view_js))
    return cases


# ---------- Part B: one case's detail page ----------

def _table_to_dict(table):
    # Turns a label/value table (<th>Label</th><td>Value</td>) into {"Label": "Value"}
    data = {}
    for row in table.find_elements(By.TAG_NAME, "tr"):
        headers = row.find_elements(By.TAG_NAME, "th")
        values = row.find_elements(By.TAG_NAME, "td")
        for header, value in zip(headers, values):
            data[_text(header)] = _text(value)
    return data


def _label_table(details_box, css):
    # Same as _table_to_dict, but returns {} instead of crashing if the table is missing
    tables = details_box.find_elements(By.CSS_SELECTOR, css)
    return _table_to_dict(tables[0]) if tables else {}


def _last_hearing_date(history_rows):
    # Case History column 2 = "Business on Date" = the date a hearing actually happened.
    # ISO dates ('2026-10-09') sort correctly as plain text, so max() gives the latest.
    dates = []
    for row in history_rows:
        cells = row.find_elements(By.TAG_NAME, "td")
        if len(cells) >= 2:
            date = normalize_date(_text(cells[1]))
            if date:
                dates.append(date)
    return max(dates) if dates else None


def parse_case_detail(details_box):
    """The #CSAdvName detail box -> dict of the case's detail fields."""
    case_details = _label_table(details_box, "table.case_details_table")
    case_status = _label_table(details_box, "table.case_status_table")
    history_rows = details_box.find_elements(By.CSS_SELECTOR, "table.history_table tbody tr")
    order_rows = details_box.find_elements(By.CSS_SELECTOR, "table.order_table tbody tr")
    headings = details_box.find_elements(By.ID, "chHeading")

    court_number, judge = split_court_and_judge(case_status.get("Court Number and Judge"))
    next_hearing = normalize_date(case_status.get("Next Hearing Date"))

    return {
        "courtName": _text(headings[0]) if headings else None,
        "courtNumber": court_number,
        "judgeName": judge,
        "filingDate": normalize_date(case_details.get("Filing Date")),
        "firstHearingDate": normalize_date(case_status.get("First Hearing Date")),
        "previousHearingDate": _last_hearing_date(history_rows),
        "nextHearingDate": next_hearing,
        "caseStage": case_status.get("Case Stage"),
        # We searched "Pending" cases; a pending case always has a next date.
        # Disposed cases (no next date) haven't been seen yet, so don't guess.
        "caseStatus": "PENDING" if next_hearing else "UNKNOWN",
        "hearingCount": len(history_rows),
        "orderCount": len(order_rows),
    }
