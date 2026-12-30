(ns tech.thomas-sojka.shopping-cards.meal-plans-test
  (:require [cljs.test :refer-macros [deftest is]]
            [tech.thomas-sojka.shopping-cards.meal-plans :as meals]))

(deftest one-save-per-meal-slot
  (let [meal {:date (js/Date. 2026 11 30)
              :type :meal-type/lunch
              :recipe {:recipe/name "Soup"}}
        save (fn [db selection]
               (meals/add-meal {:db db} [:meal/add selection]))
        first-save (save {} meal)
        pending (:db first-save)
        same-day (assoc meal :date (js/Date. 2026 11 30 12))]
    (is (= "2026-12-30-lunch" (get-in first-save [:firestore/add-doc :key])))
    (is (nil? (save pending same-day)))
    (is (nil? (save {:meals [(assoc meal :id "legacy-id")]} same-day)))
    (is (some? (save pending (assoc meal :type :meal-type/dinner))))
    (is (some? (save pending (assoc meal :date (js/Date. 2026 11 31)))))))
