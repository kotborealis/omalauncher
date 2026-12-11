# Android widgets

Use `AndroidWidget { id: 123 }` to embed an Android home-screen widget inside an OWL widget. The ID is the non-negative app widget ID shown by the launcher when transferring the widget into OWL.

The Android widget must be bound in Omalauncher and removed from the standalone home screen first. It cannot appear in both places or in more than one OWL widget at once. Keep its binding; transfer it from the home tile's contextual menu rather than deleting it.

The launcher uses the embedded view's measured size to update the Android provider's size options.

## Horizontal carousel

Use an ordinary scrolling `Row` and size each embedded widget with OWL:

```owl
widget "Android widgets" {
  meta { owl: 31 }
  Row {
    scroll: true
    AndroidWidget { id: 123; width: 240; height: 160 }
    AndroidWidget { id: 124; width: 240; height: 160 }
  }
}
```

Each card's width and height are in dp, and order is the order in the OWL file. The Android provider still owns its view and state: its buttons and other native interactions work as provided, and OWL does not read or change its internal state. A provider may consume touch gestures, so horizontal swipes starting on its content may be handled by the provider instead of scrolling the row; swipe on unoccupied row space if needed.
