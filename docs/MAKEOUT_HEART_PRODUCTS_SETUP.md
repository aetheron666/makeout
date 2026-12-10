# MakeOut — Google Play Heart products setup

This is the owner-side checklist for the five consumable Heart packages. The app
never invents a price: the Heart Store shows the `formattedPrice` that Google
Play returns for the eligible one-time purchase option. Until the products below
exist **and are active in India**, the store correctly shows "price unavailable"
and the buy buttons stay disabled.

- Play Console: <https://play.google.com/console/>
- Official one-time product guide:
  <https://support.google.com/googleplay/android-developer/answer/16430488>
- Official testing guide: <https://developer.android.com/google/play/billing/test>

---

## 1. The five products

| Product ID | Hearts | Title | Target INR |
|---|---:|---|---:|
| `makeout_hearts_300` | 300 | 300 Hearts | ₹50 |
| `makeout_hearts_650` | 650 | 650 Hearts | ₹89 |
| `makeout_hearts_999` | 999 | 999 Hearts | ₹250 |
| `makeout_hearts_2000` | 2,000 | 2,000 Hearts | ₹499 |
| `makeout_hearts_5000` | 5,000 | 5,000 Hearts | ₹999 |

The IDs are fixed by the app and by the `heart_products` rows the backend
already ships. Do not rename them: a different ID is a product the app never
queries.

The backend catalogue was verified against the deployed project: all five IDs
are returned by `get_heart_store_products`.

---

## 2. Create or repair each product

1. Open **Monetize with Play → Products → One-time products**.
2. If the product exists, open it. If not, choose **Create product**.
3. **Product ID**: paste the exact ID from the table. It cannot be changed after
   creation, so a typo means deleting and recreating the product.
4. **Name**: the title in the table (this is what Play shows on the sheet).
5. **Description**: one short sentence, for example
   "300 Hearts for MakeOut — like, Super Like and unlock the people who liked you."
6. **Purchase option** (Google now models a one-time product as one or more
   purchase options):
   - Purchase type: **Buy** (a one-time, consumable purchase — not "Rent",
     not a subscription).
   - Keep a **base option** with no offer ID. The app reads the eligible
     one-time offer Play returns.
7. **Price**: set India (INR) to the target price above. Add other countries only
   if you want them; leaving a country out hides the product there.
8. **Digital content / service**: classify it as digital content (in-game or app
   currency), not physical goods.
9. **Save**, then **Activate** the purchase option, then confirm the product
   itself shows as **Active**.

A product that is **Draft**, or whose purchase option is **Inactive**, is not
returned by Play Billing for purchase. That is the most common reason a price
does not appear.

---

## 3. Country availability

Play only sells a product in a country where:

- the product is available (India must be ticked), and
- the buyer's Google Play country matches, and
- the price for that country is set.

An Indian Play account with the products enabled for India is the minimum for
the target prices to appear. A device whose Play country is somewhere else will
show that country's price, or nothing at all if the product is not available
there.

---

## 4. Testing track (required before any real price appears)

1. Upload the **same application ID** (`com.makeout.app`) to **Test and release →
   Testing → Internal testing**.
   The debug build adds `applicationIdSuffix = ".debug"`, so a sideloaded debug
   APK is a *different* package and can never show production products.
2. Add the test accounts under **Testers**.
3. Add the same accounts under **Setup → License testing** so purchases are not
   charged.
4. Have each tester open the opt-in link and install from Play.
5. Make sure Play Store itself is up to date on the device.

A sideloaded build, an un-opted-in account, or an account that is not a license
tester will not see the products.

---

## 5. Server-side purchase verification

The app grants Hearts only after `verify-heart-purchase` validates the token with
the Google Play Developer API. That function needs Play Console API access:

1. **Play Console → Setup → API access**: link the Google Cloud project.
2. Create a **service account** in Google Cloud and enable the
   **Google Play Android Developer API**.
3. In Play Console, grant that service account access to the MakeOut app with
   permission to **view financial data / manage orders**.
4. Download the service-account JSON key and store it as a **Supabase secret**
   (for example `GOOGLE_PLAY_SERVICE_ACCOUNT_JSON`), never in the APK, the repo
   or client code.
5. Reference: <https://developers.google.com/android-publisher/getting_started>

Without this, the purchase sheet still opens, but the wallet cannot be credited
safely, and the app refuses to credit on the client callback alone.

---

## 6. Verification report

Client-side checks (no Play Console access from this machine):

| Product ID | Backend catalogue | Play product exists | Purchase option active | India available | Price returned |
|---|---|---|---|---|---|
| `makeout_hearts_300` | Verified | Console check required | Console check required | Console check required | Not verified — needs an opted-in Play test account |
| `makeout_hearts_650` | Verified | Console check required | Console check required | Console check required | Not verified |
| `makeout_hearts_999` | Verified | Console check required | Console check required | Console check required | Not verified |
| `makeout_hearts_2000` | Verified | Console check required | Console check required | Console check required | Not verified |
| `makeout_hearts_5000` | Verified | Console check required | Console check required | Console check required | Not verified |

"Not verified" is deliberate: this build machine has no Play Console access, no
enrolled test account and no Play Store, so a real `formattedPrice` cannot be
read here. The app's behaviour is verifiable without them: with no offers it
shows a product-unavailable message, disabled cards and a refresh control, and
it never displays a price it did not receive from Play.

What the app logs (`adb logcat -s PlayBilling`) when something is wrong:

```
not purchasable on this account: makeout_hearts_300 (check product state,
purchase option and country availability)
```

And the Billing response code from `queryProductDetailsAsync` is logged as
`queryProductDetails: <code> <debugMessage>`.

---

## 7. Troubleshooting

| Symptom | Likely cause | Fix |
|---|---|---|
| All five show "price unavailable" | Products not created, or no active purchase option | Create/activate them in One-time products |
| Only some are missing | Those products are draft, inactive, or not priced for the buyer's country | Activate and price for India |
| Prices appear in the console but not in the app | App installed from a sideload or a different package (`com.makeout.app.debug`) | Install from the internal testing track |
| `BILLING_UNAVAILABLE` (3) | Play Store missing/outdated, or the account is not a tester | Update Play Store, opt in as a tester |
| `ITEM_UNAVAILABLE` (4) | Product not available for this account/country | Check country availability and product state |
| Purchase succeeds but no Hearts | Server verification not configured, or pending payment | Complete the API access steps; pending purchases credit only after Play reports PURCHASED |
| `ITEM_ALREADY_OWNED` (7) | Previous purchase not consumed yet | Reopen the Hearts screen; the app recovers and verifies unconsumed purchases |

Prices are never hardcoded. The only INR numbers in the repo are the owner's
target prices in the backend `heart_products` table (used for the catalogue and
analytics), not what the customer is charged or shown.
