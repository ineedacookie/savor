# Savor

Android meal planner built with Kotlin and Jetpack Compose. Recipes and weekly plans are stored locally in SQLite and app preferences.

## Gemini connection

Enter a Google AI Studio API key once in Settings. Savor encrypts it with Android Keystore on this device, then sends meal planning, recipe, prompt-refinement, and shopping-list requests directly to Gemini. API usage is billed separately from a Gemini app subscription. A public release should proxy requests through a private server instead of embedding user keys in the client.

Gemini chat can search, add, or update saved recipes and can propose a deletion for you to confirm. The app keeps a recent text transcript on this device. Requests use only a short recent exchange, which can be turned off in the chat menu. Attached photos are sent with their original request.

Try “Find and add a one-pan chicken dinner with chickpeas.” Gemini searches Budget Bytes, The Mediterranean Dish, and RecipeTin Eats through their public recipe search pages, then verifies the matching recipes. A search by itself returns source links. Ask to add a recipe to save it locally. To import from another publisher, paste its recipe link and tap **Add recipes**.

To import multiple recipes from a Pinterest board, paste the original publisher links into one Savor chat message, one per line, then tap **Add recipes**. Open a Pin and use **Visit site** to get its publisher link. Savor reports unreadable links and skips recipes already in the collection. You can put filtering instructions above the links.

## Included

- Weekly Mediterranean meal plans with breakfast, lunch, dinner, and snacks. The calendar starts empty until you generate a plan.
- Dark theme, previous/next week navigation, a shortcut back to this week, and a day strip that opens on today. Plans for other weeks remain saved locally.
- Editable meal-planning prompt and Gemini prompt-refinement action.
- Local recipe collection with manual add, edit, delete, and 1–5 star ratings.
- Gemini chat with photo attachments and recipe-page import. Savor resizes photos before sending. Send a public recipe link to ask about it, or tap **Add recipes** to import it. Gemini URL Context reads the publisher page. Login-protected, paywalled, or blocked pages cannot be imported.
- Expanded meal cards, step-by-step cooking view, ingredient quantities scaled by servings, cooking notes, and estimated nutrition per serving. Shopping lists use the adjusted quantities.
- Shopping lists for selected days with a persistent checklist. The Walmart handoff copies grocery text in sections for pasting into Sparky.
- JSON export of recipes, meal plans, and the shopping list from Settings.

Direct cart integration would need ingredient-to-product matching, local store availability, and Walmart partner access. See [Walmart's grocery API](https://walmart.io/docs/opd/taxonomy/grocery-introduction).

## Open and build

Open this folder in Android Studio with Android SDK 35 and JDK 17 or newer. Let Gradle sync, then run the `app` configuration on an Android device or emulator. Build a debug APK with `./gradlew assembleDebug`.
