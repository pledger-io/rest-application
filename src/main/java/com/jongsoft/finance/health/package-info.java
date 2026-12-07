/// # Health
/// > Calculate deterministic financial health scores and store monthly snapshots.
///
/// ## Boundary
/// - `lookup-health-snapshot`
/// - `compute-health`
///
/// ## Requirements
/// ### R1
/// - R1.1 — When a component requests a snapshot for a month, the application shall look up the
/// corresponding health snapshot.
///
/// ### R2
/// - R2.1 Calculate historical snapshots over the configured trailing window of completed months,
/// ending with the requested month and using the user's primary currency.
/// - R2.2 Score savings rate, debt-to-income, and budget adherence using model version 1. Their
/// respective weights are 35%, 35%, and 30%. Redistribute weights among the available components.
/// - R2.3 Round the weighted score to a whole number and assign a rating. Store the algorithm
/// version with the snapshot.
/// - R2.4 When the window contains no income, mark the snapshot as `INSUFFICIENT_DATA` and leave
/// its overall score and rating unset.
///
/// ## Entities
/// - HealthSnapshot, HealthComponent
package com.jongsoft.finance.health;
