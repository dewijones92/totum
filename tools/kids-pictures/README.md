# The pictures of the kids' corner

`pictures.tsv` says which picture of [Fluent Emoji](https://github.com/microsoft/fluentui-emoji) (3D, by Microsoft, MIT licence) stands for which
word. `fetch.sh <folder>` fetches them at the pinned revision, checks each against its git blob hash, and makes them WebP. The finished files are in
`app/src/main/assets/kids/pictures`. The build does not run this.

`own.py` writes the drawings that are ours (the castle, the plane and the rest; Mango draws itself, in `:lib:kids`) as `app/src/main/res/drawable/kids_*.xml`. The build does not run it either.
