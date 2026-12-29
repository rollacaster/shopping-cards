(ns tech.thomas-sojka.shopping-cards.ingredients-test
  (:require [cljs.test :refer-macros [deftest is]]
            [tech.thomas-sojka.shopping-cards.ingredients :as sut]))

(deftest prevent-duplicate-ingredients
  (let [db {:ingredients/ready? true
            :ingredients [{:ingredient/name "Frischkäse "}
                          {:ingredient/name "Rote Bete"}
                          {:ingredient/name "Erdbeeren"}]}
        add (fn [state value]
              (sut/add-effects {:db state} [:ingredients/add {:ingredient/name value}]))]
    (doseq [value ["  " " FRISCHKÄSE" "Frischka\u0308se" "rote   bete" "Erdbeere"]]
      (is (nil? (add db value))))
    (is (nil? (add {} "Brot")))
    (let [result (add db "  Roggen  Brot ")]
      (is (= "Roggen Brot" (get-in result [:firestore/add-doc :data :ingredient/name])))
      (is (nil? (add (:db result) "Roggen Brot"))))))
