# UNext: A Priority Queue-Based Appointment Scheduling System for Healthcare Clinics

A research project for **Data Structures and Algorithms (CIT10333P)**
College of Information Technology, University of Negros Occidental – Recoletos, Inc.
Submitted to Mr. Maxil S. Urocay, MSCS candidate

**Group members:** Parojillo, Kaye E. · Tarrosa, Adrian B. · Tupas, Princess Rose S.

## Project description

UNext is a desktop clinic appointment and queue system built with Java Swing. Patients request an appointment, the chosen doctor accepts or declines it, and accepted appointments go into a queue ordered by date, urgency and time, which clinic staff call one by one.

## Features

- **Patient information form** with validation (11-digit contact number, email format).
- **Book Appointment**: service, doctor, consultation type (Face-to-Face / Online Meeting), check-up condition and a date and 30-minute time slot (9:00 AM – 5:00 PM).
- **Doctor Portal**: accept or decline requests, set availability (Available / Offline). Accepted online consultations get a meeting link.
- **Check Status**: view the queue and your booking status; cancel with a reason, with **Undo Cancel / Redo Cancel**.
- **Manage Queue**: Call Next, Mark Completed, Send Back to Queue, Cancel, and View Records & Reports.
- **Ask Doctor Availability** and a **Notifications** page.

## Data structures and algorithms

| Concept | Where it is used |
|---|---|
| Queue (`LinkedList`) | Accepted appointments in serving order |
| Priority ordering (`Comparator` sort) | Earliest date, then priority (High → Average → Low), then time |
| Stacks (`ArrayDeque`) | Undo / redo of patient cancellations (LIFO) |
| Lists (`ArrayList`) | Pending requests and completed / cancelled / declined records |
| Map (`LinkedHashMap`) | Doctor availability status |

Priority comes from the patient's check-up condition: severe/urgent = **High**, ongoing/follow-up = **Average**, routine/preventive = **Low**. Only appointments dated today are `WAITING` and get a queue number; future-dated ones are `SCHEDULED` and cannot be called until their date.

## Requirements

- **JDK 8 or higher** (developed with JDK 21). A JDK is needed, not just a JRE.
- Any editor or IDE that supports Java Swing (IntelliJ IDEA, Eclipse, NetBeans, VS Code).
- No external libraries, database or internet connection required.

## Project structure

```
UNextApp/
├── src/UNextApp.java   # complete source code
├── assets/UN.jpeg      # window icon (other images are optional)
├── README.md
└── .gitignore
```

The app loads images from a relative `assets` folder, so **run it from the project root**. If an image is missing it falls back to text/emoji icons.

## How to run

**Option A – IDE:** open the project folder, then run the `main` method of `UNextApp` in `src/UNextApp.java`.

**Option B – command line (from the project root):**

```bash
git clone https://github.com/<your-username>/<your-repo>.git
cd <your-repo>
javac -d out src/UNextApp.java
java -cp out UNextApp
```

## Sample inputs

| Field | Value |
|---|---|
| Full name | Kaye Parojillo |
| Email | kaye@email.com |
| Address | Purok Lirio, Brgy. Taculing |
| Contact number | 09123456789 |
| Password | 123456 (sample only; not stored) |
| Date | Today (can be called immediately) or any future date |
| Time | 9:00 AM |
| Service | General Checkup |
| Doctor | Dr. Santos - General Medicine |
| Consultation type | Face-to-Face |
| Check-up status / urgency | Ongoing condition / follow-up (Average) |

Suggested demo flow: fill in the form → book the appointment → open **Doctor Portal** and accept it → open **Manage Queue** and click **Call Next** → **Mark Completed** → **View Records & Reports**.

## Current limitations

- No secured database: data is kept in memory and lost when the program closes.
- Data accuracy and manual entry errors: only the contact number and email are format-checked.
- No real-time synchronization: all roles run in one program window.
- The online meeting link is a placeholder and the password is not used for real authentication.