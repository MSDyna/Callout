# Callout: product scope and implementation boundary

## Core workflow
1. An administrator creates a callout with mission type and meeting address.
2. Members whose availability is Unavailable are excluded.
3. Eligible members can respond Acknowledged, En Route, or On Scene.
4. The administrator sees the current response and response timestamps.
5. The administrator closes the callout.

## Current prototype
The root `index.html` demonstrates the workflow in one browser. Local browser storage is not encrypted, and the Admin/Member views are not separate devices.

## Production requirements
A production system needs reviewed identity and access controls, secure device storage, dependable delivery semantics, membership revocation and recovery, encrypted transport, and independent security testing. Push provider acceptance must not be represented as member delivery or acknowledgment. Generic push payloads should not contain mission type or meeting address. Deployment requires agency approval and review of records, privacy, security, procurement, and emergency communications requirements.
