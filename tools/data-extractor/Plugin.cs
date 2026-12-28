// Parts of the export logic are adapted from StationeersStationpediaExtractor, see THIRD_PARTY_LICENSE.
using System;
using System.Collections.Generic;
using System.Diagnostics;
using System.IO;
using System.Linq;
using System.Reflection;
using Assets.Scripts;
using Assets.Scripts.Objects;
using Assets.Scripts.Objects.Electrical;
using Assets.Scripts.Objects.Items;
using Assets.Scripts.Objects.Motherboards;
using Assets.Scripts.Objects.Pipes;
using Assets.Scripts.UI;
using BepInEx;
using HarmonyLib;
using Newtonsoft.Json;
using Newtonsoft.Json.Linq;
using Reagents;

namespace Ic10DataExtractor
{
    /// <summary>
    /// Writes enums.json and stationpedia.json once the game has loaded its data, then ends the process.
    /// </summary>
    [BepInPlugin("com.niikelion.ic10-data-extractor", "IC10 Data Extractor", "1.0.0")]
    public class Plugin : BaseUnityPlugin
    {
        private void Awake()
        {
            var target = AccessTools.Method(typeof(Stationpedia), nameof(Stationpedia.Regenerate));
            new Harmony(Info.Metadata.GUID).Patch(target, postfix: new HarmonyMethod(typeof(Plugin), nameof(Export)));
        }

        private static void Export()
        {
            var output = Environment.GetEnvironmentVariable("IC10_EXTRACT_OUTPUT");
            if (string.IsNullOrEmpty(output)) return;
            try
            {
                if (Localization.CurrentLanguage != LanguageCode.EN)
                    throw new InvalidOperationException("The game language has to be English");
                File.WriteAllText(Path.Combine(output, "enums.json"), EnumExport.Build().ToString(Formatting.Indented) + "\n");
                StationpediaExport.Write(Path.Combine(output, "stationpedia.json"));
                File.WriteAllText(Path.Combine(output, "done"), "");
            }
            catch (Exception e)
            {
                File.WriteAllText(Path.Combine(output, "error"), e.ToString());
            }
            // Ends the process before the headless game starts hosting a server.
            Process.GetCurrentProcess().Kill();
        }
    }

    internal static class EnumExport
    {
        private const BindingFlags PrivateField = BindingFlags.NonPublic | BindingFlags.Instance;

        public static JObject Build()
        {
            var script = new JObject();
            var basic = new JObject();
            foreach (var source in ProgrammableChip.InternalEnums)
            {
                var type = source.GetType();
                var types = (Array)type.GetField("_types", PrivateField).GetValue(source);
                var names = (string[])type.GetField("_names", PrivateField).GetValue(source);
                var enumName = types.GetType().GetElementType().Name;
                var isBasic = type.Name.StartsWith("BasicEnum");
                var key = isBasic ? (string)type.GetField("_typeString", PrivateField).GetValue(source) : enumName;

                var values = new JObject();
                for (var i = 0; i < names.Length; i++)
                {
                    var value = types.GetValue(i);
                    // Basic enum names are prefixed with the enum they belong to.
                    values[names[i].Substring(names[i].IndexOf('.') + 1)] = new JObject
                    {
                        ["value"] = Convert.ToInt64(value),
                        ["deprecated"] = source.IsDeprecated(i),
                        ["description"] = Describe(value)
                    };
                }
                (isBasic ? basic : script).Add(string.IsNullOrEmpty(key) ? "_unnamed" : key,
                    new JObject { ["enumName"] = enumName, ["values"] = values });
            }
            return new JObject { ["scriptEnums"] = script, ["basicEnums"] = basic };
        }

        private static string Describe(object value)
        {
            switch (value)
            {
                case LogicType type: return LogicBase.GetLogicDescription(type);
                case LogicSlotType type: return LogicBase.GetLogicDescription(type);
                default: return "";
            }
        }
    }

    /// <summary>
    /// Exports only what the plugin consumes. Entries are written one per line and sorted by name to keep diffs readable.
    /// </summary>
    internal static class StationpediaExport
    {
        public static void Write(string path)
        {
            var pages = Stationpedia.StationpediaPages
                .Where(page => !string.IsNullOrEmpty(page.PrefabHashString))
                .OrderBy(page => page.PrefabName, StringComparer.Ordinal)
                .Select(page => Line(Page(page)));
            var reagents = Reagent.AllReagentsSorted
                .OrderBy(reagent => reagent.TypeNameShort, StringComparer.Ordinal)
                .Select(reagent => Entry(reagent.TypeNameShort, ReagentInfo(reagent)));
            var commands = Enum.GetValues(typeof(ScriptCommand)).Cast<ScriptCommand>()
                .OrderBy(command => command.ToString(), StringComparer.Ordinal)
                .Select(command => Entry(command.ToString(), new JObject
                {
                    ["desc"] = ProgrammableChip.GetCommandDescription(command),
                    ["example"] = ProgrammableChip.GetCommandExample(command)
                }));

            File.WriteAllText(path,
                "{\n\"gameVersion\": " + JsonConvert.ToString(GameVersion()) +
                ",\n\"scriptCommands\": {\n" + string.Join(",\n", commands) +
                "\n},\n\"reagents\": {\n" + string.Join(",\n", reagents) +
                "\n},\n\"pages\": [\n" + string.Join(",\n", pages) + "\n]\n}\n");
        }

        // The first line of version.ini has the form "UPDATEVERSION=Update 0.2.6437.27829".
        private static string GameVersion() =>
            File.ReadLines(Path.Combine(UnityEngine.Application.streamingAssetsPath, "version.ini")).First().Split(' ').Last();

        private static string Line(JObject value) => value.ToString(Formatting.None);
        private static string Entry(string name, JObject value) => JsonConvert.ToString(name) + ": " + Line(value);

        private static JObject ReagentInfo(Reagent reagent)
        {
            var result = new JObject { ["Hash"] = reagent.Hash, ["Unit"] = reagent.Unit };
            var sources = ElectronicReader.GetAllSources(reagent);
            if (sources != null)
            {
                var items = new JObject();
                foreach (var item in sources) items[item.PrefabName] = item.QuantityPerUse;
                result["Sources"] = items;
            }
            return result;
        }

        private static JObject Page(StationpediaPage page)
        {
            var result = new JObject
            {
                ["Key"] = page.Key,
                ["PrefabName"] = page.PrefabName,
                ["PrefabHash"] = page.PrefabHash
            };
            if (page.SlotInserts.Count > 0)
                result["SlotInserts"] = new JArray(page.SlotInserts.Select(slot => new JObject
                {
                    ["SlotName"] = slot.SlotName, ["SlotType"] = slot.SlotType, ["SlotIndex"] = slot.SlotIndex
                }));

            var thing = Prefab.Find(page.PrefabName);
            if (thing is ILogicable logicable) result["LogicInfo"] = LogicInfo(thing, logicable);
            if (thing is IResourceConsumer consumer)
                result["ResourceConsumer"] = new JObject
                {
                    ["ConsumedResources"] = new JArray(consumer.GetResourcesUsed().Select(item => item.PrefabName)),
                    ["ProcessedReagents"] = new JArray(Reagent.AllReagentsSorted.Where(consumer.CanProcess).Select(reagent => reagent.Hash))
                };
            if (thing is SimpleFabricatorBase fabricator)
            {
                var recipes = new JObject();
                foreach (var recipe in fabricator.Recipes) recipes[recipe.Key.PrefabName] = Recipe(recipe.Value);
                result["Device"] = new JObject { ["Fabricator"] = new JObject { ["Recipes"] = recipes } };
            }
            return result;
        }

        private static JObject Recipe(object recipe) => new JObject(JObject.FromObject(recipe).Properties()
            .Where(field => (field.Value.Type == JTokenType.Float || field.Value.Type == JTokenType.Integer) && (double)field.Value != 0));

        private static JObject LogicInfo(Thing thing, ILogicable logicable)
        {
            var device = thing as Device;
            var slots = new JObject();
            for (var i = 0; i < thing.Slots.Count; i++)
            {
                if (thing.Slots[i] == null) continue;
                var index = i;
                slots[i.ToString()] = Access(Enum.GetValues(typeof(LogicSlotType)).Cast<LogicSlotType>(),
                    type => logicable.CanLogicRead(type, index),
                    type => device != null && device.CanLogicWrite(type, index));
            }
            return new JObject
            {
                ["LogicTypes"] = Access(Enum.GetValues(typeof(LogicType)).Cast<LogicType>(), logicable.CanLogicRead, logicable.CanLogicWrite),
                ["LogicSlotTypes"] = slots
            };
        }

        private static JObject Access<T>(IEnumerable<T> types, Func<T, bool> canRead, Func<T, bool> canWrite)
        {
            var result = new JObject();
            foreach (var type in types)
            {
                var access = (canRead(type) ? "Read" : "") + (canWrite(type) ? "Write" : "");
                if (access != "") result[type.ToString()] = access;
            }
            return result;
        }
    }
}
