# The flags of the kids' corner

One flag for each language, from [flag-icons](https://github.com/lipis/flag-icons) (MIT licence), all three drawn for the same 4:3 shape. `fetch.py <folder>` fetches
them at the pinned revision, checks each against its git blob hash, and writes them as Android vector drawables, which stay sharp at every size. The finished
files are `core/kids/src/main/res/drawable/kids_flag_*.xml`; `ui/kids/Flags.kt` says which language has which. The build does not run this. Fluent Emoji, where the
other pictures come from, has no flags of countries.
