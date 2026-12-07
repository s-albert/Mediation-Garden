# Sequence Builder paid add-on

The Build / Start a Sequence button now checks ownership through Google Play before opening the existing builder. Individual profiles remain free. This is a one-time, non-consumable purchase, not a subscription.

## Play Console setup

1. Upload a signed app bundle for application ID `at.koan.meditationgarden` to an internal testing track.
2. Create a one-time product with ID `sequence_builder`. This must match `SequenceAddon.PRODUCT_ID`.
3. Configure one permanent **buy** purchase option (no rental, no consumption, no multi-quantity), set its price and country availability, and activate it.
4. Add license testers and have them install the app through the testing track using their test Google Play account.
5. Test checkout with the license tester payment methods before publishing.

Price comes from Google Play; the application does not hard-code an amount. Product creation, price, and publication are not performed by this code change.

## Behavior and limitations

- Ownership is queried when opening the sequence builder and on activity resume.
- The purchase is acknowledged before the builder unlocks. It is never consumed.
- Pending payments do not unlock the feature. On return to the app, purchases are queried again.
- Cancellation leaves the feature locked. Failed lookups can be retried by tapping the sequence button again.
- Existing owners are restored automatically. The purchase dialog also offers Restore purchase.
- No entitlement is stored in JSON backups or local preferences. A successful Play ownership check is required to open the builder; offline access is not implemented.
- Closing the activity releases the billing connection.
- This implementation trusts purchase results returned by the Play Billing client. It does not implement server-side purchase token verification or real-time developer notifications. Before production, add backend verification against the Google Play Developer API for stronger fraud protection and refund handling. No billing backend exists in this repository.
- A local debug build cannot validate real checkout or catalog availability; those require the configured Play testing track.

## Verification

Build and existing tests: `:app:assembleDebug :app:testDebugUnitTest`.

On the Play internal testing track, verify:

- Unowned account sees the localized price and can cancel without opening the builder.
- Successful purchase opens the builder, and reopening/reinstalling restores ownership without another charge.
- Pending payment stays locked, then unlocks after approval and returning to the app.
- Declined payment, unavailable Play Store, and network failure leave the builder locked and allow retry.
- Restore on an unowned account reports that no purchase was found.
- Revoke/refund the test purchase, reopen the feature after Play updates ownership, and confirm it is locked again.
- Rotate or leave the app during checkout and acknowledgement, then reopen the feature and verify restoration.

Reference: https://developer.android.com/google/play/billing/integrate
