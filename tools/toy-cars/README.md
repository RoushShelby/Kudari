# Toy cars for the map marker

`render.js` draws the pictures in `app/src/main/assets/garage/toy/`. The cars are shapes in a shader, so there is no 3D model file.

    node tools/toy-cars/render.js app/src/main/assets/garage/toy

It needs Playwright with Chromium and takes about 8 minutes. Each body (`ToyShape`) has sheets of 6 by 7 pictures, 192 px each:

- `<body>-base.webp`: everything but the paint (glass, lights, tires, reflections, shadow).
- `<body>-paint.webp`, `<body>-wheels.webp`: how bright the paint and the wheels are. Black where there is none.
  The app multiplies them by the picked color and adds them to the base.
- `<body>-scoop-…` and `<body>-wing-…`: the same for a hood scoop and a rear wing. Only the pixels that they change
  are there; the rest is see-through.

Pictures 0 to 36 are the car on the tilted map, turned 0 to 180 degrees in steps of 5. The other half is mirrored in the app.
Picture 37 is the car seen from straight above. `ToySheet` in `MapCar.kt` must match these numbers.
