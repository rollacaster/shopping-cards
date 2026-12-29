// Use a demo project and loopback addresses even if production credentials are installed.
const { initializeApp } = require("firebase/app");
const {
  getAuth,
  connectAuthEmulator,
  signInWithEmailAndPassword,
} = require("firebase/auth");
const {
  getFirestore,
  connectFirestoreEmulator,
  doc,
  writeBatch,
  terminate,
} = require("firebase/firestore");
const projectId = "demo-shopping-cards";
const app = initializeApp({ projectId, apiKey: projectId });
const auth = getAuth(app);
const authUrl = "http://127.0.0.1:9099";
connectAuthEmulator(auth, authUrl);
const db = getFirestore(app);
connectFirestoreEmulator(db, "127.0.0.1", 8081);
const batch = writeBatch(db);
function add(collection, id, data) {
  batch.set(doc(db, collection, id), data);
  return data;
}
const ingredients = [
  "Tomaten",
  "Paprika",
  "Zwiebeln",
  "Zucchini",
  "Champignons",
  "Kartoffeln",
  "Spaghetti",
  "Reis",
  "Feta",
  "Eier",
  "Milch",
  "Äpfel",
  "Brot",
  "Kichererbsen",
  "Karotten",
];
const ids = ingredients.map((name, i) => {
  const id = "demo-i" + i;
  add("ingredients", id, {
    "ingredient/id": id,
    "ingredient/name": name,
    "ingredient/category":
      "ingredient-category/" +
      ([
        "beilage",
        "beilage",
        "käse&co",
        "eier",
        "milch&co",
        "obst",
        "brot&co",
        "konserven",
      ][i - 6] || "gemüse"),
  });
  return id;
});
const recipes = [
  [
    "Tomaten-Feta-Salat",
    "🍅",
    "7c3333",
    [
      [0, 4],
      [8, 150, "g"],
      [2, 1],
    ],
  ],
  [
    "Gemüsereis",
    "🍚",
    "386650",
    [
      [7, 200, "g"],
      [3, 1],
      [1, 2],
      [14, 2],
    ],
  ],
  [
    "Pilzomelett",
    "🍳",
    "75502c",
    [
      [9, 4],
      [4, 200, "g"],
      [10, 50, "ml"],
    ],
  ],
  [
    "Spaghetti mit Tomatensoße",
    "🍝",
    "883b20",
    [
      [6, 250, "g"],
      [0, 5],
      [2, 1],
    ],
  ],
  [
    "Kichererbsensalat",
    "🥗",
    "346046",
    [
      [13, 1, "Dose"],
      [1, 1],
      [0, 2],
      [8, 100, "g"],
    ],
  ],
  [
    "Ofenkartoffeln mit Feta",
    "🥔",
    "534472",
    [
      [5, 600, "g"],
      [8, 150, "g"],
      [3, 1],
    ],
  ],
].map(([name, icon, color, parts], i) => {
  const id = "demo-r" + i;
  const svg =
    '<svg xmlns="http://www.w3.org/2000/svg" width="600" height="300"><rect width="100%" height="100%" fill="#' +
    color +
    '"/><text x="15" y="200" font-size="130" opacity=".65">' +
    icon +
    "</text></svg>";
  return add("recipes", id, {
    "recipe/id": id,
    "recipe/name": name,
    "recipe/type": "recipe-type/" + (i % 2 ? "normal" : "fast"),
    "recipe/image":
      "data:image/svg+xml;base64," + Buffer.from(svg).toString("base64"),
    "recipe/cooked-with": parts.map(([j, n, u], k) => ({
      "cooked-with/id": id + "-" + k,
      "cooked-with/ingredient": ids[j],
      "cooked-with/amount": n,
      "cooked-with/amount-desc": n + (u ? " " + u : ""),
      ...(u ? { "cooked-with/unit": u } : {}),
    })),
  });
});
recipes.forEach((recipe, i) => {
  const date = new Date();
  date.setHours(0, 0, 0, 0);
  date.setDate(date.getDate() + Math.floor(i / 2));
  const id = "demo-m" + i;
  add("meal-plans", id, {
    id,
    date,
    type: "meal-type/" + (i % 2 ? "dinner" : "lunch"),
    recipe,
  });
});
for (const i of [11, 12, 10, 9, 1, 0]) {
  const id = "demo-s" + i;
  add("shopping-items", id, {
    "shopping-item/id": id,
    "shopping-item/ingredient-id": ids[i],
    "shopping-item/content": ingredients[i],
    "shopping-item/status": "open",
    "shopping-item/created-at": new Date(),
    "shopping-item/amount": i === 11 ? 3 : 1,
  });
}

async function run() {
  // Reuse a household UID only inside the demo project to exercise the exact deployed rules.
  const email = "demo@example.test",
    password = "local-demo";
  const response = await fetch(
    authUrl +
      "/identitytoolkit.googleapis.com/v1/projects/" +
      projectId +
      "/accounts",
    {
      method: "POST",
      headers: {
        Authorization: "Bearer owner",
        "Content-Type": "application/json",
      },
      body: JSON.stringify({
        localId: "HmfUOp1euBbHregqbpZlQV4ZqHB3",
        email,
        password,
      }),
    },
  );
  if (!response.ok) throw Error(await response.text());
  await signInWithEmailAndPassword(auth, email, password);
  await batch.commit();
  console.log("Local sample data ready. Sign in with", email, "/", password);
}
run()
  .catch((error) => {
    console.error(error.message);
    process.exitCode = 1;
  })
  .finally(() => terminate(db));
