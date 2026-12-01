# Object Marker Names

Labels on Object Markers (the browser's port of RuneLite's Object Indicators). No RuneLite or Plugin Hub plugin
does this, so the look follows Ground Markers' tile labels. Off on fresh installs; it needs Object Markers on.

- Shift + right-click a marked object: **Mark label**, under **Unmark object**, opens the chatbox input. An empty
  label removes it.
- A marker with no label shows its object's name (**Name unlabelled markers**, on by default).
- Labels draw at the centre of the object's footprint, on the ground, in the marker's border colour (**Use marker
  color**) or **Label color**.
- Saved in config group `objectmarkernames` as `region_<regionId>`, keyed like Object Markers' points (object id,
  region tile, plane), so a label follows its marker into every instance copied from that tile.
