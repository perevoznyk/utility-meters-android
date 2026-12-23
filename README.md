# Utility Meters

Open this folder in Android Studio (latest stable), let Gradle sync, then Run. SDK 37 is required.

## Load your history
Copy `meters-history-backup.json` to the phone, then in the app: Data -> Restore backup.

## How figures are calculated
- Consumption = difference between two readings. A reading in the first half of a month counts for the month before.
- Gaps over 45 days are spread evenly over the months and marked "estimated".
- Replaced meter: (new value - start value) + (old final - previous), the latter only if you enter the old final value.
- "Same month, other years" excludes the month shown.
- Purple = differs by more than the threshold (default 30%) and by at least 2 units.
- Incomplete years are compared with the same months of the previous year.

## Bill periods
The Yearly tab follows the bills: electricity and gas March to March, water October to October (changeable on the Data tab). "Period 2025" starts in 2025. Readings are monthly, so totals can differ slightly from the bill, which uses its own meter dates.

## Notes
- The reminder is inexact and can arrive some minutes late.
- Photo recognition suggests numbers; always check them. Mechanical dials may be read poorly.
