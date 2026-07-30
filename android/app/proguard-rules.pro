# Firestore maps documents onto these classes reflectively, so their fields must
# survive shrinking or every deserialized post comes back with null values.
-keep class com.omnipost.app.data.model.** { *; }
