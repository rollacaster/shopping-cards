(ns tech.thomas-sojka.shopping-cards.shopping-items-test
  (:require [cljs.test :refer-macros [deftest is testing]]
            [tech.thomas-sojka.shopping-cards.fixtures :as fixtures]
            [tech.thomas-sojka.shopping-cards.shopping-items :as sut]))

(def sort-order ["6c0740a2-24a0-4aa7-9548-60c79bac6fec"
                  "bbaba432-0330-4043-90c6-3d3df2fac57b"
                  "dc1b7bdc-9f9e-4751-b935-468919d39030"
                  "e0fb50e5-ec7f-4b80-9456-e9f9d2fbd68f"])

(deftest shopping-items
  (testing "create possible list"
    (is (= (sut/create-possible-shopping-items sort-order [fixtures/meal])
           [["6c0740a2-24a0-4aa7-9548-60c79bac6fec" "1 Paprika"]
            ["bbaba432-0330-4043-90c6-3d3df2fac57b" "1 Onion"]
            ["dc1b7bdc-9f9e-4751-b935-468919d39030" "1 Carrot"]
            ["e0fb50e5-ec7f-4b80-9456-e9f9d2fbd68f" "1 Mushroom"]])))

  (testing "create shopping list"
    (is (= (mapv
            #(select-keys % [:shopping-item/ingredient-id
                             :shopping-item/content
                             :shopping-item/status])
            (sut/create-shopping-list
             #{"6c0740a2-24a0-4aa7-9548-60c79bac6fec"
               "dc1b7bdc-9f9e-4751-b935-468919d39030"
               "bbaba432-0330-4043-90c6-3d3df2fac57b"
               "e0fb50e5-ec7f-4b80-9456-e9f9d2fbd68f"}
             [["6c0740a2-24a0-4aa7-9548-60c79bac6fec" "1 Paprika"]
              ["dc1b7bdc-9f9e-4751-b935-468919d39030" "1 Carrot"]
              ["e0fb50e5-ec7f-4b80-9456-e9f9d2fbd68f" "1 Mushroom"]
              ["bbaba432-0330-4043-90c6-3d3df2fac57b" "1 Onion"]]))
           [{:shopping-item/ingredient-id "6c0740a2-24a0-4aa7-9548-60c79bac6fec",
             :shopping-item/content "1 Paprika",
             :shopping-item/status :open}
            {:shopping-item/ingredient-id "dc1b7bdc-9f9e-4751-b935-468919d39030",
             :shopping-item/content "1 Carrot",
             :shopping-item/status :open}
            {:shopping-item/ingredient-id "e0fb50e5-ec7f-4b80-9456-e9f9d2fbd68f",
             :shopping-item/content "1 Mushroom",
             :shopping-item/status :open}
            {:shopping-item/ingredient-id "bbaba432-0330-4043-90c6-3d3df2fac57b",
             :shopping-item/content "1 Onion",
             :shopping-item/status :open}]))))

(deftest shopping-list-batch
  (let [cofx {:db {:app/loading false}
              :meals-without-shopping-list [{:id "lunch"} {:id "dinner"}]}
        event [:shopping-item/create {:items [["a" "Onion"] ["b" "Carrot"]]
                                      :selected-items #{"a"}}]
        {:keys [db] batch :firestore/write-batch} (sut/create-effects cofx event)
        [[path id item]] (:sets batch)]
    (is (:app/loading db))
    (is (nil? (sut/create-effects (assoc cofx :db db) event)))
    (is (= 1 (count (:sets batch))))
    (is (= "shopping-items" path))
    (is (= id (:shopping-item/id item)))
    (is (= "a" (:shopping-item/ingredient-id item)))
    (is (= [["meal-plans" "lunch" {:shopping-list true}]
            ["meal-plans" "dinner" {:shopping-list true}]]
           (:updates batch)))))

(deftest all-ingredients-in-stock
  (let [effects (sut/create-effects {:db {} :meals-without-shopping-list [{:id "lunch"}]}
                                    [:shopping-item/create {:items [["a" "Onion"]]
                                                            :selected-items #{}}])]
    (is (empty? (get-in effects [:firestore/write-batch :sets])))
    (is (= [["meal-plans" "lunch" {:shopping-list true}]]
           (get-in effects [:firestore/write-batch :updates])))))

(deftest group-shopping-list-by-shop
  (let [ingredients [{:ingredient/id "a" :ingredient/name "Tomaten"}
                     {:ingredient/id "b" :ingredient/name "Tofu" :ingredient/shop "rewe"}
                     {:ingredient/id "c" :ingredient/name "Hafermilch" :ingredient/shop "rewe"}
                     {:ingredient/id "d" :ingredient/name "Tabs" :ingredient/shop "amazon"}
                     {:ingredient/id "e" :ingredient/name "Brot" :ingredient/shop "penny"}]
        entries (mapv (fn [id] {:shopping-item/ingredient-id id :shopping-item/content id})
                      ["b" "a" "d" "e" "c"])]
    (testing "groups by shop in shop order while preserving Penny item order within each group"
      (is (= [{:shop "penny" :label "Penny" :items ["a" "e"]}
              {:shop "rewe" :label "Rewe" :items ["b" "c"]}
              {:shop "amazon" :label "Amazon" :items ["d"]}]
             (mapv #(update % :items (partial mapv :shopping-item/ingredient-id))
                   (sut/group-by-shop entries ingredients)))))

    (testing "defaults all items without a shop to Penny"
      (is (= [{:shop "penny" :label "Penny" :items ["a" "e"]}]
             (mapv #(update % :items (partial mapv :shopping-item/ingredient-id))
                   (sut/group-by-shop (filter #(#{"a" "e"} (:shopping-item/ingredient-id %)) entries)
                                      ingredients)))))))
