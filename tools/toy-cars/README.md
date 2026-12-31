# Toy cars for the map marker

`render.js` draws the pictures in `app/src/main/assets/garage/toy/`. The cars are shapes in a shader, so there is no 3D model file.

    node tools/toy-cars/render.js app/src/main/assets/garage/toy

It needs Playwright with Chromium. Each body has two sheets of 6 by 7 pictures, 192 px each:

- `<body>-base.webp`: everything but the paint (glass, lights, wheels, reflections, shadow).
- `<body>-paint.webp`: how bright the paint is. Black where there is no paint.
  The app multiplies it by the car's color and adds it to the base.

Pictures 0 to 36 are the car on the tilted map, turned 0 to 180 degrees in steps of 5. The other half is mirrored in the app.
Picture 37 is the car seen from straight above. `ToySheet` in `MapCar.kt` must match these numbers.
