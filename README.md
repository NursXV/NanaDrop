# NanaDrop

**NanaDrop** is an Android digital marketplace application for browsing, filtering, and trading game keys, gaming accounts, and subscriptions, built with **Kotlin**, **Jetpack Compose**, and **MVVM**.

## Main Features

- **Marketplace & Catalog:** Browse listings, search in real time, filter by category (`Keys`, `Accounts`, `Subscriptions`) or hide sold items, sort listings, and create, edit, or delete your own listings.
- **Listing Details & Navigation:** View detailed product information and navigate between screens using `Navigation Compose` with argument passing and back-stack handling.
- **Shopping Cart & Escrow Orders:** Add digital goods to the shopping cart, checkout into escrow, and manage purchases and sales (`Dispute`, `Cancel`, `Confirm`).
- **Wallet & Profile:** Track available and frozen escrow balances, view transaction history (`FREEZE` / `RELEASE`), and manage user profile and theme preferences.
- **REST API Integration:** Fetch remote data using `Retrofit`, `Kotlin Coroutines`, and `StateFlow` with `Loading`, `Success`, `Error` (`Retry`), and `Empty` UI states.
- **Local Persistence & Preferences:** Store listings, orders, and wallet data locally in `Room` and persist user preferences in `Preferences DataStore` across app restarts.
- **JSON Export & Import (File Storage):** Export listings to a `.json` file and import listings back with duplicate checking and `Snackbar` status messages.

## Tech Stack

- **Language:** Kotlin
- **UI:** Jetpack Compose, Material 3
- **Architecture:** MVVM (`ViewModel`, `StateFlow` / `Flow`, Repository)
- **Local Storage:** Room Database, Preferences DataStore
- **Networking:** Retrofit, Kotlin Coroutines
- **File Storage:** `ActivityResultContracts`, `ContentResolver` (`Dispatchers.IO`)

## Screenshots

![NanaDrop App Showcase](screenshots/showcase.png)

## Team & Contribution

- **Zhuma Nursultan (NursX):** App architecture (MVVM), Jetpack Compose UI screens, Navigation Compose, Room & DataStore persistence, Retrofit API integration, and JSON export/import feature.